package com.project.payflow.wallet;

import com.project.payflow.customer.CustomerService;
import com.project.payflow.transaction.dto.TransactionHistoryResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TransactionHistoryTests {
    private static final String PATH = "/api/v1/wallets/{customerId}/transactions";

    @Autowired private CustomerService customers;
    @Autowired private WalletService wallets;
    @Autowired private JdbcTemplate jdbc;
    @LocalServerPort private int port;

    private Long aditi;
    private Long bob;
    private RestClient client;

    @BeforeEach
    void setUp() {
        client = RestClient.create("http://localhost:" + port);
        String suffix = UUID.randomUUID() + "@example.com";
        aditi = customers.registerCustomer("Aditi", "a-" + suffix).getId();
        bob = customers.registerCustomer("Bob", "b-" + suffix).getId();
    }

    @Test
    void emptyWalletHistoryReturnsEmptyArrayEvenWhenAnotherWalletHasDeposits() {
        wallets.deposit(bob, BigDecimal.TEN);
        assertEquals(0, history(aditi).length);
    }

    @Test
    void unknownCustomerReturnsNotFound() {
        int status = client.get().uri(PATH, -1L)
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(404, status);
    }

    @Test
    void includesBothTransferDirectionsAndOnlyTheCustomersOwnActivity() {
        wallets.deposit(aditi, new BigDecimal("1000.00"));
        wallets.deposit(bob, new BigDecimal("50.00"));
        wallets.transfer(aditi, bob, new BigDecimal("300.00"));
        wallets.transfer(bob, aditi, new BigDecimal("125.00"));
        wallets.withdraw(aditi, new BigDecimal("25.00"));

        var entries = history(aditi);
        assertEquals(4, entries.length);
        assertEntry(entries[0], "WITHDRAWAL", "25.00");
        assertEntry(entries[1], "TRANSFER", "125.00");
        assertEntry(entries[2], "TRANSFER", "300.00");
        assertEntry(entries[3], "DEPOSIT", "1000.00");

        var other = history(bob);
        assertEquals(3, other.length);
        assertEquals(entries[1].transactionId(), other[0].transactionId());
        assertEquals(entries[2].transactionId(), other[1].transactionId());
        assertEntry(other[2], "DEPOSIT", "50.00");
    }

    @Test
    void sortsByNewestTimestampThenHighestIdForTies() {
        wallets.deposit(aditi, BigDecimal.ONE);
        wallets.deposit(aditi, BigDecimal.TEN);
        wallets.deposit(aditi, new BigDecimal("20.00"));

        // Make the first insert newest and give the remaining two the same timestamp.
        assertEquals(3, jdbc.update("""
                UPDATE transactions SET created_at = CASE WHEN amount = 1
                    THEN TIMESTAMPTZ '2026-01-02 00:00:00+00'
                    ELSE TIMESTAMPTZ '2026-01-01 00:00:00+00' END
                WHERE destination_wallet_id = (SELECT id FROM wallet WHERE customer_id = ?)
                """, aditi));

        var entries = history(aditi);
        assertEquals(3, entries.length);
        assertEntry(entries[0], "DEPOSIT", "1.00");
        assertEquals(Instant.parse("2026-01-02T00:00:00Z"), entries[0].createdAt());
        assertEquals(entries[1].createdAt(), entries[2].createdAt());
        assertTrue(entries[1].transactionId() > entries[2].transactionId());
    }

    private TransactionHistoryResponse[] history(Long customerId) {
        var response = client.get().uri(PATH, customerId).retrieve().toEntity(TransactionHistoryResponse[].class);
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        return response.getBody();
    }

    private void assertEntry(TransactionHistoryResponse entry, String type, String amount) {
        assertNotNull(entry.transactionId());
        assertEquals(type, entry.type());
        assertEquals(0, new BigDecimal(amount).compareTo(entry.amount()));
        assertEquals("COMPLETED", entry.status());
        assertNotNull(entry.createdAt());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("""
                DELETE FROM transactions t USING wallet w
                WHERE w.customer_id IN (?, ?) AND w.id IN (t.source_wallet_id, t.destination_wallet_id)
                """, aditi, bob);
        jdbc.update("DELETE FROM wallet WHERE customer_id IN (?, ?)", aditi, bob);
        jdbc.update("DELETE FROM customer WHERE id IN (?, ?)", aditi, bob);
    }
}

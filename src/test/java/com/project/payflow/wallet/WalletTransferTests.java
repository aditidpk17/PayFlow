package com.project.payflow.wallet;

import com.project.payflow.customer.CustomerService;
import com.project.payflow.wallet.dto.WalletTransferRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WalletTransferTests {
    @Autowired private CustomerService customers;
    @Autowired private WalletService wallets;
    @Autowired private JdbcTemplate jdbc;
    @LocalServerPort private int port;

    private final String suffix = UUID.randomUUID() + "@example.com";
    private Long low;
    private Long high;
    private RestClient client;

    @BeforeEach
    void setUp() {
        client = RestClient.create("http://localhost:" + port);
        low = customers.registerCustomer("Aditi", "a-" + suffix).getId();
        high = customers.registerCustomer("Bob", "b-" + suffix).getId();
        assertTrue(low < high);
        wallets.deposit(low, new BigDecimal("1000.00"));
        wallets.deposit(high, new BigDecimal("500.00"));
    }

    @Test
    void lowerIdSendsToHigherId() {
        assertEquals(200, transfer(low, high, 300));
        assertState("700.00", "800.00", 1);
        assertTransfer(low, high, 300);
    }

    @Test
    void higherIdSendsToLowerId() {
        assertEquals(200, transfer(high, low, 200));
        assertState("1200.00", "300.00", 1);
        assertTransfer(high, low, 200);
    }

    @Test
    void rejectsSelfTransfer() {
        assertEquals(400, transfer(low, low, 100));
        assertState("1000.00", "500.00", 0);
    }

    @Test
    void checksFundsOnSenderEvenWhenReceiverIsLockedFirst() {
        assertEquals(409, transfer(high, low, 600));
        assertState("1000.00", "500.00", 0);
    }

    @Test
    void oppositeTransfersBothComplete() throws Exception {
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var forward = pool.submit(() -> {
                start.await(5, SECONDS);
                return transfer(low, high, 300);
            });
            var reverse = pool.submit(() -> {
                start.await(5, SECONDS);
                return transfer(high, low, 200);
            });
            assertEquals(200, forward.get(15, SECONDS));
            assertEquals(200, reverse.get(15, SECONDS));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, SECONDS));
        }

        assertState("900.00", "600.00", 2);
        assertTransfer(low, high, 300);
        assertTransfer(high, low, 200);
    }

    private int transfer(Long from, Long to, int amount) {
        return client.post().uri("/api/v1/wallets/transfer")
                .body(new WalletTransferRequest(from, to, BigDecimal.valueOf(amount)))
                .exchange((request, response) -> response.getStatusCode().value());
    }

    private void assertState(String lowBalance, String highBalance, int transfers) {
        assertEquals(new BigDecimal(lowBalance), balance(low));
        assertEquals(new BigDecimal(highBalance), balance(high));
        assertEquals(transfers, jdbc.queryForObject("""
                SELECT count(*) FROM transactions t
                JOIN wallet w ON w.id = t.source_wallet_id
                WHERE w.customer_id IN (?, ?) AND t.transaction_type = 'TRANSFER'
                """, Integer.class, low, high));
    }

    private BigDecimal balance(Long customerId) {
        return jdbc.queryForObject("SELECT balance FROM wallet WHERE customer_id = ?", BigDecimal.class, customerId);
    }

    private void assertTransfer(Long sender, Long receiver, int amount) {
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM transactions t
                JOIN wallet src ON src.id = t.source_wallet_id
                JOIN wallet dst ON dst.id = t.destination_wallet_id
                WHERE src.customer_id = ? AND dst.customer_id = ? AND t.amount = ?
                  AND t.transaction_type = 'TRANSFER' AND t.status = 'COMPLETED'
                """, Integer.class, sender, receiver, amount));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("""
                DELETE FROM transactions t USING wallet w
                WHERE w.customer_id IN (?, ?) AND w.id IN (t.source_wallet_id, t.destination_wallet_id)
                """, low, high);
        jdbc.update("DELETE FROM wallet WHERE customer_id IN (?, ?)", low, high);
        jdbc.update("DELETE FROM customer WHERE id IN (?, ?)", low, high);
    }
}

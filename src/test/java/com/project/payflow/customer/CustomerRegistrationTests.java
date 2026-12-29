package com.project.payflow.customer;

import com.project.payflow.common.exception.CustomerAlreadyExistsException;
import com.project.payflow.wallet.Wallet;
import com.project.payflow.wallet.WalletRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

// Keep the test outside a transaction so the service controls commit and rollback.
@SpringBootTest
class CustomerRegistrationTests {
    @Autowired
    private CustomerService service;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private WalletRepository wallets;

    private final String email = UUID.randomUUID() + "@example.com";

    @AfterEach
    void removeTestRegistration() {
        jdbc.update("DELETE FROM wallet WHERE customer_id IN (SELECT id FROM customer WHERE email = ?)", email);
        jdbc.update("DELETE FROM customer WHERE email = ?", email);
    }

    @Test
    void registrationCreatesCustomerAndZeroBalanceWallet() {
        Customer customer = service.registerCustomer("Aditi", email);

        assertEquals("Aditi", jdbc.queryForObject(
                "SELECT name FROM customer WHERE id = ? AND email = ?", String.class, customer.getId(), email));
        BigDecimal balance = jdbc.queryForObject(
                "SELECT balance FROM wallet WHERE customer_id = ?", BigDecimal.class, customer.getId());
        assertEquals(0, BigDecimal.ZERO.compareTo(balance));
    }

    @Test
    void duplicateEmailPreservesOriginalRegistration() {
        Customer original = service.registerCustomer("Aditi", email);

        assertThrows(CustomerAlreadyExistsException.class, () -> service.registerCustomer("Another", email));

        assertEquals(original.getId(), jdbc.queryForObject(
                "SELECT id FROM customer WHERE email = ?", Long.class, email));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM wallet WHERE customer_id = ?", Integer.class, original.getId()));
    }

    @Test
    void walletSaveFailureRollsBackCustomerInsert() {
        var failure = new DataIntegrityViolationException("Simulated wallet save failure");
        doAnswer(invocation -> {
            // This query shares the service transaction and can see the uncommitted insert.
            assertEquals(1, customerCount());
            throw failure;
        }).when(wallets).save(any(Wallet.class));

        var thrown = assertThrows(DataIntegrityViolationException.class, () -> service.registerCustomer("Aditi", email));
        assertSame(failure, thrown);
        assertEquals(0, customerCount(), "Customer insert should have rolled back");
    }

    private int customerCount() {
        return jdbc.queryForObject("SELECT count(*) FROM customer WHERE email = ?", Integer.class, email);
    }
}

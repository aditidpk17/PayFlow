package com.project.payflow.wallet;

import com.project.payflow.common.exception.InsufficientBalanceException;
import com.project.payflow.customer.CustomerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class WalletConcurrencyTests {
    private static final int TASKS = 100;
    private static final int WORKERS = 10;
    private static final BigDecimal AMOUNT = BigDecimal.TEN;

    @Autowired private CustomerService customers;
    @Autowired private WalletService wallets;
    @Autowired private JdbcTemplate jdbc;

    private final String email = UUID.randomUUID() + "@example.com";

    @Test
    void singleDepositPersists() {
        Long id = register();
        deposit(id);
        assertEquals(0, AMOUNT.compareTo(balance(id)));
    }

    @Test
    void concurrentDepositsPreserveEveryCredit() throws InterruptedException {
        Long id = register();
        var pool = Executors.newFixedThreadPool(WORKERS);
        // Only the first wave can reach the gate before the queue starts draining.
        var ready = new CountDownLatch(WORKERS);
        var start = new CountDownLatch(1);
        var finished = new CountDownLatch(TASKS);
        var failures = new ConcurrentLinkedQueue<Throwable>();

        try {
            for (int i = 0; i < TASKS; i++) {
                pool.execute(() -> {
                    try {
                        ready.countDown();
                        if (!start.await(15, SECONDS)) {
                            throw new IllegalStateException("Start gate timed out");
                        }
                        deposit(id);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        failures.add(e);
                    } catch (Throwable e) {
                        failures.add(e);
                    } finally {
                        finished.countDown();
                    }
                });
            }
            assertTrue(ready.await(10, SECONDS), "Workers failed to reach the start gate");
            start.countDown();
            assertTrue(finished.await(60, SECONDS), () -> finished.getCount() + " tasks unfinished");
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, SECONDS), "Deposit workers failed to stop");
        }

        if (!failures.isEmpty()) {
            fail(failures.size() + " deposit tasks failed", failures.peek());
        }
        BigDecimal expected = AMOUNT.multiply(BigDecimal.valueOf(TASKS));
        BigDecimal actual = balance(id);
        System.out.printf("%d deposits completed. Expected INR %s, persisted INR %s%n", TASKS, expected, actual);
        assertEquals(expected.setScale(2), actual, "Concurrent deposits lost credits");
    }

    @Test
    void concurrentWithdrawsPreserveEveryDebit() throws InterruptedException {
        Long id = register();
        BigDecimal openingBalance = AMOUNT.multiply(BigDecimal.valueOf(TASKS));
        wallets.deposit(id, openingBalance);
        assertEquals(openingBalance.setScale(2), balance(id));

        var pool = Executors.newFixedThreadPool(WORKERS);
        // Only the first wave can reach the gate before the queue starts draining.
        var ready = new CountDownLatch(WORKERS);
        var start = new CountDownLatch(1);
        var finished = new CountDownLatch(TASKS);
        var failures = new ConcurrentLinkedQueue<Throwable>();

        try {
            for (int i = 0; i < TASKS; i++) {
                pool.execute(() -> {
                    try {
                        ready.countDown();
                        if (!start.await(15, SECONDS)) {
                            throw new IllegalStateException("Start gate timed out");
                        }
                        withdraw(id);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        failures.add(e);
                    } catch (Throwable e) {
                        failures.add(e);
                    } finally {
                        finished.countDown();
                    }
                });
            }
            assertTrue(ready.await(10, SECONDS), "Workers failed to reach the start gate");
            start.countDown();
            assertTrue(finished.await(60, SECONDS), () -> finished.getCount() + " tasks unfinished");
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, SECONDS), "Withdrawal workers failed to stop");
        }

        if (!failures.isEmpty()) {
            fail(failures.size() + " withdrawal tasks failed", failures.peek());
        }
        assertEquals(BigDecimal.ZERO.setScale(2), balance(id), "Concurrent withdrawals lost debits");
        assertEquals(TASKS, jdbc.queryForObject("""
                SELECT COUNT(*) FROM transactions t
                JOIN wallet w ON w.id = t.source_wallet_id
                WHERE w.customer_id = ? AND t.transaction_type = 'WITHDRAWAL'
                  AND t.status = 'COMPLETED' AND t.amount = ?
                """, Integer.class, id, AMOUNT));
    }

    @Test
    void onlyOneOfTwoConcurrentWithdrawalsCanSpendTheAvailableFunds() throws Exception {
        Long id = register();
        BigDecimal amount = new BigDecimal("800.00");
        wallets.deposit(id, new BigDecimal("1000.00"));
        assertEquals(new BigDecimal("1000.00"), balance(id));

        var start = new CyclicBarrier(2);
        Callable<Boolean> attempt = () -> {
            start.await(10, SECONDS);
            try {
                wallets.withdraw(id, amount);
                return true;
            } catch (InsufficientBalanceException expected) {
                return false;
            }
        };

        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(attempt);
            var second = pool.submit(attempt);
            assertNotEquals(first.get(15, SECONDS), second.get(15, SECONDS),
                    "Exactly one withdrawal should succeed and one should fail for insufficient funds");
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, SECONDS), "Withdrawal workers failed to stop");
        }

        assertEquals(new BigDecimal("200.00"), balance(id));
        // queryForObject also fails if there are zero or multiple completed withdrawals.
        assertEquals(amount, jdbc.queryForObject("""
                SELECT t.amount FROM transactions t
                JOIN wallet w ON w.id = t.source_wallet_id
                WHERE w.customer_id = ? AND t.transaction_type = 'WITHDRAWAL'
                  AND t.status = 'COMPLETED'
                """, BigDecimal.class, id));
    }

    private Long register() {
        Long id = customers.registerCustomer("Concurrency test", email).getId();
        assertEquals(0, balance(id).signum());
        return id;
    }

    private void deposit(Long id) {
        wallets.deposit(id, AMOUNT);
    }

    private void withdraw(Long id) {
        wallets.withdraw(id, AMOUNT);
    }

    private BigDecimal balance(Long id) {
        return jdbc.queryForObject("SELECT balance FROM wallet WHERE customer_id = ?", BigDecimal.class, id);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("""
                DELETE FROM transactions t USING wallet w, customer c
                WHERE c.email = ? AND w.customer_id = c.id
                  AND w.id IN (t.source_wallet_id, t.destination_wallet_id)
                """, email);
        jdbc.update("DELETE FROM wallet WHERE customer_id IN (SELECT id FROM customer WHERE email = ?)", email);
        jdbc.update("DELETE FROM customer WHERE email = ?", email);
    }
}

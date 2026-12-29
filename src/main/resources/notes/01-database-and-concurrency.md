# PayFlow — Database and concurrency

**24 December 2026 · Session 1**

## Product and architecture

PayFlow is a simulated INR digital wallet and payment platform, not a real banking integration. MVP: customer registration, one wallet per customer, simulated deposits, wallet transfers, balance enquiries, transaction history and status. No overdrafts. Reversals, reconciliation and asynchronous notifications are later features.

Financial invariants: positive amounts; no unintended negative balances; internal transfers conserve funds; no partial postings or duplicate financial effects; immutable, auditable posted financial history.

| Technology | Rationale |
|---|---|
| Java / Spring Boot | Familiar language, business logic, APIs and transaction management |
| PostgreSQL | Relational integrity, multi-record ACID transactions, locking and indexing |
| Flyway | Repeatable, version-controlled schema evolution |
| Docker Compose | Reproducible local dependencies |
| Kafka (later) | Decouple notifications and analytics; explore outbox and delivery guarantees |
| Redis (if needed) | Caching/rate limiting; never authorize spending from stale cached balances |
| Testcontainers / JUnit / k6 | Integration, correctness and load testing |
| Spring AI / MCP / RAG (later) | Read-only AI capabilities, outside payment execution |

Start with a modular monolith, not microservices. PostgreSQL is simpler than Cassandra for coordinated relational financial updates; MongoDB also supports multi-document transactions but is not needed here. Introduce distributed components only for a demonstrated requirement. Proposed learning benchmarks: 100 requests/s and p99 below 500 ms under a defined workload; not validated targets.

## Data model and constraints

- `customers`: identity/profile.
- `wallets`: ownership and current balance; each customer has at most one wallet.
- `transactions`: business event, type, amount, reference and lifecycle.
- `ledger_accounts`: customer liability accounts and internal settlement accounts.
- `ledger_entries`: accounting postings; each references one transaction and one ledger account. A transaction can have multiple entries, and an account can have multiple entries.

```sql
customer_id BIGINT NOT NULL UNIQUE REFERENCES customers(id)
```

Foreign key ensures existence; UNIQUE enforces at most one wallet per customer; NOT NULL requires ownership. Creating customer and wallet together atomically ensures both are created together (other write paths must preserve this rule). Primary keys identify rows; CHECK constraints enforce row-level invariants, e.g. non-negative balances. A row CHECK alone cannot enforce balanced totals across multiple ledger entries.

### Money

Use `NUMERIC(19,2)` and Java `BigDecimal` (17 integer digits, 2 fractional digits). Binary floating point is approximate: `0.1 + 0.2` may yield `0.30000000000000004`. BIGINT in paise is another exact alternative. Define rounding rules and validate scale at the API boundary; PostgreSQL numeric with fixed scale can round excess fractional digits.

```java
BigDecimal amount = new BigDecimal("125.50");
```

### Denormalisation

Store current wallet balance for fast reads and immutable ledger entries as authoritative history. The balance is derived state; update both within one database transaction and reconcile them periodically. Trade-off: faster reads, more write complexity and consistency obligations.

## Accounting and payment lifecycle

A transaction describes what happened; ledger entries describe its accounting impact. A transfer of ₹2,000 from A to B creates one business transaction and two postings. A's wallet decreases ₹2,000 and B's increases ₹2,000. In formal PayFlow accounting, debit A's wallet liability and credit B's wallet liability. Total debits equal total credits. Signed wallet balance changes are not the same as formal debit/credit labels.

A ₹5,000 simulated bank deposit: debit settlement bank asset ₹5,000, credit customer wallet liability ₹5,000. PayFlow owes the wallet balance to the customer. Simulated external bank funding supplies the deposit; it is not an internal transfer that conserves total customer wallet balances.

| State | Meaning |
|---|---|
| PENDING | Accepted; final outcome not yet known |
| COMPLETED | Intended financial postings committed |
| FAILED | Confirmed failure without intended financial effects |

A network timeout is an ambiguous outcome: the remote operation may have succeeded despite a lost response. Do not automatically mark it failed. Idempotency ensures retries of the same logical request do not create duplicate financial effects. A reversal is a new compensating transaction linked to the original; do not delete or overwrite posted history. Proposed later reversal policy: reject if recipient funds are insufficient.

## ACID and Spring transactions

| Property | Meaning |
|---|---|
| Atomicity | Debit, credit, transaction and ledger postings commit together or roll back together |
| Consistency | Correct transactions and enforced constraints preserve defined invariants |
| Isolation | Concurrent operations interact according to the selected isolation guarantees |
| Durability | Committed data survives failures within configured durability guarantees |

```java
@Transactional
public void transfer(TransferRequest request) {
    debitSender(request);
    creditReceiver(request);
    saveTransaction(request);
    createLedgerEntries(request);
}
```

Conceptual example, not a complete implementation. By default unchecked exceptions trigger rollback; checked exceptions generally need explicit configuration. Swallowed exceptions and self-invocation may interfere with proxy-based transaction management. External API calls and Kafka publishing are not automatically atomic with a PostgreSQL commit. If a failed transaction status must survive rollback, record it separately after confirming the outcome. Atomicity alone does not prevent race conditions.

## Concurrency control

Race condition: correctness depends on the ordering of concurrent operations. Lost update: two threads read ₹10,000, each deducts ₹8,000 and writes ₹2,000; both transfers may succeed despite insufficient funds. Java `synchronized` and semaphores do not coordinate independent JVMs. Use database concurrency control across application instances.

### Pessimistic locking

```sql
SELECT balance FROM wallets WHERE id = 101 FOR UPDATE;
```

Acquire the row lock in the same transaction as the validation and update. Conflicting writers/lock requests wait; unrelated wallets can proceed. JPA: `@Lock(LockModeType.PESSIMISTIC_WRITE)` on the repository query. Ordinary MVCC reads need not wait.

### Optimistic locking

```java
@Version
private Long version;
```

Detect stale updates using a version field. If a concurrent writer changes the version, roll back the conflicting transaction and retry with fresh data when safe. Useful when conflicts are infrequent.

### Atomic conditional update

```sql
UPDATE wallets SET balance = balance - 8000
WHERE id = 101 AND balance >= 8000;
```

At PostgreSQL Read Committed, competing updates wait and re-evaluate the predicate against the updated row. Zero affected rows means missing wallet or insufficient funds in this example. Still group the debit, credit and postings in one transaction; validate the amount is positive.

| Strategy | Main trade-off |
|---|---|
| Pessimistic | Explicit lock waiting; deadlock risk |
| Optimistic | Detect conflicts; retries under contention |
| Conditional update | Simple atomic deduction; more complex business rules may need other mechanisms |

## Deadlocks

Example: T1 locks wallet 101 then requests 102; T2 locks 102 then requests 101. Each waits for the other. Four Coffman conditions: mutual exclusion, hold and wait, no preemption, circular wait.

Prevention: acquire wallet locks in a globally consistent order, regardless of transfer direction.

```java
long firstId = Math.min(senderId, receiverId);
long secondId = Math.max(senderId, receiverId);
// Inside the same transaction; reject self-transfers if disallowed.
Wallet first = walletRepository.findByIdForUpdate(firstId);
Wallet second = walletRepository.findByIdForUpdate(secondId);
```

This removes circular wait for wallet locks if every relevant code path follows the order. Other deadlocks remain possible. PostgreSQL detects deadlocks and aborts one transaction; retry the whole transaction safely with idempotency and bounded backoff.

## Resources

- [PostgreSQL constraints](https://www.postgresql.org/docs/current/ddl-constraints.html)
- [PostgreSQL numeric types](https://www.postgresql.org/docs/current/datatype-numeric.html)
- [Java 21 BigDecimal](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/math/BigDecimal.html)
- [PostgreSQL transactions](https://www.postgresql.org/docs/current/tutorial-transactions.html)
- [PostgreSQL explicit locking and deadlocks](https://www.postgresql.org/docs/current/explicit-locking.html)
- [PostgreSQL transaction isolation](https://www.postgresql.org/docs/current/transaction-iso.html)
- [Spring @Transactional](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html)
- [Spring rollback behaviour](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/rolling-back.html)
- [Spring Data JPA locking](https://docs.spring.io/spring-data/jpa/reference/jpa/locking.html)
- [Flyway migrations](https://documentation.red-gate.com/flyway/flyway-concepts/migrations)
- [Stripe idempotent requests](https://docs.stripe.com/api/idempotent_requests)
- [Use The Index, Luke!](https://use-the-index-luke.com/) (upcoming topic)

DDIA connections: reliability/scalability/maintainability, data models, transactions, and the trouble with distributed systems (chapter titles vary by edition).

## Active recall

1. Why does a foreign key alone not enforce one wallet per customer?
2. Why is DOUBLE unsuitable for money? When could BIGINT work?
3. Why store both ledger and wallet balance? What can go wrong?
4. How does a business transaction differ from its ledger entries?
5. Why is a customer wallet a liability? How is a deposit balanced?
6. Why is a timeout not definitive failure? What does idempotency guarantee?
7. Explain a lost update using two concurrent withdrawals.
8. Why does @Transactional alone not solve concurrency problems?
9. Why are Java semaphores insufficient across multiple JVMs?
10. Compare pessimistic, optimistic and conditional updates.
11. Name the four Coffman conditions. How does ordered locking break one?
12. Why should a reversal be a new transaction?

## Practical experiments (not yet verified)

- [ ] Set up PostgreSQL and Flyway; write V1 migration independently.
- [ ] Test invalid records: duplicate wallets, orphan references, negative balances and invalid statuses.
- [ ] Reproduce a lost update with concurrent requests.
- [ ] Implement and compare pessimistic, optimistic and conditional update strategies.
- [ ] Reproduce a deadlock; prevent the wallet-lock pattern through ordering.
- [ ] Force an exception during posting and verify rollback.
- [ ] Benchmark strategies under a defined workload.

**Takeaway:** financial correctness requires constraints, atomic transactions, appropriate concurrency control and auditable financial records. No single annotation or technology guarantees all four.

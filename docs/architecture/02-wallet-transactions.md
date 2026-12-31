# PayFlow design 02 — Wallet transactions and history

**Day 2 · 30–31 December 2026 · Implemented and tested locally**

[Day 1](01-customer-registration.md) created a customer and an empty INR wallet together. Day 2 adds deposits, withdrawals, transfers and a history endpoint. The central rule is that **a successful operation commits its balance changes and one completed transaction together**. A rejected withdrawal or transfer leaves balances unchanged.

The implementation uses a Spring Boot modular monolith and PostgreSQL. Deposits and withdrawals simulate money entering and leaving PayFlow. There is no external bank call. The current history records business operations. An immutable double-entry ledger remains future work.

## 1. Follow one payment through the system

Assume Aditi has customer ID 12 and wallet ID 41. Bob has customer ID 7 and wallet ID 32. These example IDs deliberately differ because the API accepts customer IDs while the database records wallet IDs.

| Operation | Aditi's balance | Bob's balance | Row added to `transactions` |
|---|---:|---:|---|
| Register both customers | ₹0 | ₹0 | None |
| Aditi deposits ₹1,000 | ₹1,000 | ₹0 | DEPOSIT, NULL → 41, ₹1,000 |
| Aditi sends Bob ₹300 | ₹700 | ₹300 | TRANSFER, 41 → 32, ₹300 |
| Bob withdraws ₹100 | ₹700 | ₹200 | WITHDRAWAL, 32 → NULL, ₹100 |
| Bob tries to withdraw ₹250 | ₹700 | ₹200 | None. Insufficient funds. |

The transfer preserves the combined ₹1,000. After the successful withdrawal the two wallets hold ₹900 in total. Both histories show the same transfer ID. Counting that transfer twice when combining histories would overstate activity.

## 2. System design

```mermaid
flowchart TD
    Client[HTTP client] --> MVC[WalletController and request validation]
    MVC --> Service[WalletService]
    Service -->|Lock for writes or read for history| WR[WalletRepository]
    Service -->|Credit or debit| Wallet[Managed Wallet entity]
    Service -->|Save or query| TR[TransactionRepository]
    WR --> DB[(PostgreSQL)]
    TR --> DB
    Wallet -->|Hibernate flush| DB
    MVC -. Exception resolution .-> Advice[GlobalExceptionHandler]
```

| Component | Responsibility |
|---|---|
| [WalletController](../../src/main/java/com/project/payflow/wallet/WalletController.java) | Binds JSON and path variables, triggers validation, calls the service and builds HTTP responses. |
| [WalletService](../../src/main/java/com/project/payflow/wallet/WalletService.java) | Defines the transaction boundary, chooses the lookup and lock order, applies the operation and records the outcome. |
| [Wallet](../../src/main/java/com/project/payflow/wallet/Wallet.java) | Keeps the balance private. Both `credit` and `debit` reject nonpositive amounts. Debit rejects amounts greater than the balance, so a withdrawal down to zero is valid. |
| [WalletRepository](../../src/main/java/com/project/payflow/wallet/WalletRepository.java) | Provides separate locking and non-locking lookups by customer ID. |
| [Transactions](../../src/main/java/com/project/payflow/transaction/Transactions.java) and [TransactionRepository](../../src/main/java/com/project/payflow/transaction/TransactionRepository.java) | Store one business transaction per operation and retrieve the rows involving a given wallet. |
| [GlobalExceptionHandler](../../src/main/java/com/project/payflow/common/exception/GlobalExceptionHandler.java) | Translates missing wallets, insufficient funds and self-transfers into HTTP responses. |

A **database transaction** is the unit of work that commits or rolls back. A **business transaction** is a row describing a deposit, withdrawal or transfer. One database transaction can update two wallet rows and insert one business transaction.

## 3. V2 persistence model

[Flyway V2](../../src/main/resources/db/migrations/V2__create_transactions.sql) adds `transactions` alongside the [V1 customer and wallet tables](../../src/main/resources/db/migrations/V1__create_customer_and_wallet.sql).

```mermaid
erDiagram
    CUSTOMER ||--o| WALLET : owns
    WALLET o|--o{ TRANSACTIONS : source
    WALLET o|--o{ TRANSACTIONS : destination
    TRANSACTIONS {
        bigint id PK
        decimal amount
        bigint source_wallet_id FK
        bigint destination_wallet_id FK
        varchar transaction_type
        varchar status
        timestamptz created_at
        timestamptz updated_at
    }
```

The two foreign keys are individually nullable. The table-level constraint `chk_transaction_wallets` determines which combination is legal for each operation.

| Type | Source | Destination | Balance effect |
|---|---|---|---|
| DEPOSIT | NULL | Required | Credit destination |
| WITHDRAWAL | Required | NULL | Debit source |
| TRANSFER | Required | Required and different from source | Debit source and credit destination by the same amount |

- **Identity and references.** PostgreSQL generates a BIGINT transaction ID. Each supplied wallet ID must exist. A foreign key alone would still permit a self-transfer, so V2 also compares the IDs.
- **Amount.** A positive `DECIMAL(19,2)` stores the magnitude. The operation and wallet roles determine the direction. V2 excludes `NaN`. Zero is a valid wallet balance but an invalid movement.
- **Status.** V2 permits `PENDING`, `COMPLETED` and `FAILED`. The current synchronous services insert only `COMPLETED`. They do not create a failed row when a request is rejected. The earlier value `SUCCESS` violated the database check.
- **Time.** Both timestamps are required. The Java constructor supplies `Instant.now()` for each, and V2 supplies defaults for inserts that omit them. History orders by creation time, which can differ from commit order.

## 4. HTTP contract

All paths below start with `/api/v1/wallets`. Send JSON with `Content-Type: application/json`. The examples follow the balances in section 1.

| Method and path | Request body | Success |
|---|---|---|
| [POST /deposit](../../src/main/java/com/project/payflow/wallet/dto/WalletDepositRequest.java) | `{"customerId":12,"amount":1000.00}` | 200, empty body |
| [POST /transfer](../../src/main/java/com/project/payflow/wallet/dto/WalletTransferRequest.java) | `{"fromCustomerId":12,"toCustomerId":7,"amount":300.00}` | 200, empty body |
| [POST /withdraw](../../src/main/java/com/project/payflow/wallet/dto/WalletWithdrawalRequest.java) | `{"customerId":7,"amount":100.00}` | 200, empty body |
| GET /7/transactions | None | 200, JSON array |

The request records require positive, non-null IDs and amounts. `@Digits(integer = 17, fraction = 2)` limits the amount to the database precision. `@Valid` activates these checks at the HTTP boundary. Code calling the service directly bypasses MVC validation.

| Failure | HTTP result | Where it is detected |
|---|---|---|
| Missing required body field, nonpositive amount or more than two fractional digits | 400 | Request validation |
| Same sender and receiver | 400 | [SameWalletTransferException](../../src/main/java/com/project/payflow/common/exception/SameWalletTransferException.java) before either wallet is locked |
| No wallet for a requested customer | 404 | [CustomerNotFoundException](../../src/main/java/com/project/payflow/common/exception/CustomerNotFoundException.java) after lookup |
| Sender or withdrawing customer has insufficient funds | 409 | [InsufficientBalanceException](../../src/main/java/com/project/payflow/common/exception/InsufficientBalanceException.java) before subtraction |

For Bob's rejected ₹250 withdrawal the exception handler returns HTTP 409 with this body.

```json
{"message":"Insufficient balance","status":409}
```

### Reading Bob's history

`GET /api/v1/wallets/7/transactions` returns the following illustrative [response records](../../src/main/java/com/project/payflow/transaction/dto/TransactionHistoryResponse.java). The opening deposit belongs only to Aditi. The rejected withdrawal created no row.

```json
[
  {"transactionId":103,"type":"WITHDRAWAL","amount":100.00,"status":"COMPLETED","createdAt":"2026-12-31T10:30:00Z"},
  {"transactionId":102,"type":"TRANSFER","amount":300.00,"status":"COMPLETED","createdAt":"2026-12-31T10:20:00Z"}
]
```

The service resolves customer 7 to wallet 32 through `findByCustomerId`, which requests no pessimistic lock. A missing wallet produces 404. An existing wallet with no matching rows returns `200 []`.

The repository runs this JPQL query, passing the **wallet ID**.

```sql
SELECT t FROM Transactions t
WHERE t.sourceWalletId = :walletId OR t.destinationWalletId = :walletId
ORDER BY t.createdAt DESC, t.id DESC
```

Matching either side includes incoming and outgoing transfers. Database ordering removes the need for a Java comparator. The ID breaks ties deterministically. The five response fields currently omit direction and counterparty, so a client cannot infer whether a transfer was incoming or outgoing from this response alone.

## 5. Write path and atomicity

Each write enters a public `@Transactional` service method. For deposits and withdrawals, `findWalletByCustomerId` acquires a pessimistic write lock before the balance is read. A deposit passes the amount directly to `credit`. Passing the calculated final balance would add the old balance twice. A withdrawal checks available funds while holding the same lock.

The following sequence shows the transfer from customer 12 to customer 7. The receiver is locked first in this example.

```mermaid
sequenceDiagram
    participant C as Controller
    participant S as WalletService
    participant P as PostgreSQL
    C->>S: transfer(12, 7, 300)
    S->>S: Reject equal IDs
    S->>P: Lock customer 7 wallet (receiver)
    S->>P: Lock customer 12 wallet (sender)
    alt Missing wallet or insufficient funds
        S->>P: Roll back and release locks
        S-->>C: Exception mapped to 404 or 409
    else Both wallets exist and sender has funds
        S->>S: Debit wallet 41 and credit wallet 32
        S->>P: Persist transfer and flush balance changes
        S->>P: Commit and release locks
        S-->>C: Return success
    end
```

The diagram groups writes logically. Hibernate may execute the identity INSERT before flushing the wallet updates. A statement appearing in the SQL log does not imply a commit. An uncaught runtime failure during persistence rolls back the work in this transaction. Calling the public deposit and withdrawal operations separately would create two business records and misrepresent a transfer.

### Experiment 1 — Dirty checking

| Service configuration | Observed effect after calling `wallet.credit(amount)` |
|---|---|
| Service transaction, no explicit wallet save | Hibernate flushed the changed managed entity and the balance persisted. |
| No service transaction and no explicit wallet save | The HTTP request returned 200, but PostgreSQL still held the previous balance. |

The controller returned success because the in-memory change raised no exception. The experiment showed why tests must inspect committed database state. The current implementation keeps the service transaction and explicitly saves only the newly created transaction record.

## 6. Concurrency experiments

### Lost updates during deposits

Two requests can read ₹1,000, compute ₹1,500 and ₹1,300 separately, and each write an absolute balance. If ₹1,300 is written last, the ₹500 credit disappears even though both operations committed. Atomicity alone cannot protect a read followed by arithmetic in Java and a later write.

The experiment used 100 deposits of ₹10, ten worker threads and a zero-balance wallet. A start gate released the first group of workers together. A completion latch counted down in `finally`, and the test checked worker failures separately before reading the database.

| Experiment | Expected | Observed |
|---|---:|---:|
| Before locking, one representative run | ₹1,000 | ₹120, with no task exceptions |
| After pessimistic locking | ₹1,000 | ₹1,000 |

The first result varied with scheduling. The initial experiment supplied a transaction per worker using `TransactionTemplate`. The current tests invoke the service directly so that its transaction boundary is exercised.

With `@Lock(PESSIMISTIC_WRITE)`, Hibernate emitted a PostgreSQL locking clause of the form `FOR NO KEY UPDATE OF w1_0`. A competing writer for that wallet waits until the first transaction finishes. The next writer can then calculate from the updated balance. Ordinary history reads do not request this lock.

**Trade-off.** Writers for one popular wallet queue behind each other and waiting requests can occupy database connections. Different wallet rows can still be updated independently. We kept pessimistic locking for clarity. An atomic SQL increment was discussed as an alternative and remains unimplemented.

### Double spending during withdrawals

Starting with ₹1,000, two workers each attempt to withdraw ₹800. A barrier lets both workers reach the start together. The first successful transaction leaves ₹200. The second reads that balance under lock and raises `InsufficientBalanceException`. The test checks for one success, one rejection, ₹200 remaining and exactly one completed withdrawal for ₹800.

### Opposite transfers and lock order

If each request locked its sender first, A → B could hold A while waiting for B, and B → A could hold B while waiting for A. Both would wait for the other to finish. The service now orders locks by ascending **customer ID** in both directions.

| Request | First lock | Second lock | Debit | Credit |
|---|---|---|---|---|
| Aditi (12) → Bob (7) | Bob | Aditi | Aditi | Bob |
| Bob (7) → Aditi (12) | Bob | Aditi | Bob | Aditi |

The lower ID determines who gets locked first. The request determines who pays. An early implementation always debited the lower ID, so a test now exercises the higher-ID sender explicitly. This ordering prevents the two-wallet circular wait shown here. A passing concurrent run alone cannot prove freedom from every possible deadlock.

**DDIA connection.** The transactions chapter distinguishes atomicity, lost updates and explicit locking. The registration rollback, deposit race and opposite transfers demonstrate three different failure modes. Each has a different observable result in PostgreSQL.

## 7. Verification and test coverage

Use JDK 21 with the configured local development database. These integration tests create disposable customers, perform real writes and remove test transactions before wallets and customers to respect foreign keys.

```sh
docker compose up -d --wait db
mvn test
```

Run only the wallet scenarios during development with the following command.

```sh
mvn -Dtest=WalletConcurrencyTests,WalletTransferTests,TransactionHistoryTests test
```

**Verified locally — 17 tests passed, zero failures or errors.** The existing application and registration suites account for four tests. Day 2 adds thirteen wallet tests.

| Suite | Tests | What the assertions establish |
|---|---:|---|
| [WalletConcurrencyTests](../../src/test/java/com/project/payflow/wallet/WalletConcurrencyTests.java) | 4 | One deposit persists. 100 concurrent deposits reach ₹1,000. 100 withdrawals of ₹10 reduce ₹1,000 to zero with 100 completed withdrawal rows. Two competing ₹800 withdrawals produce one success. |
| [WalletTransferTests](../../src/test/java/com/project/payflow/wallet/WalletTransferTests.java) | 5 | HTTP requests exercise both ID directions, a self-transfer, insufficient sender funds and opposite concurrent transfers. The tests check balances and transaction rows after each scenario. |
| [TransactionHistoryTests](../../src/test/java/com/project/payflow/wallet/TransactionHistoryTests.java) | 4 | HTTP checks cover an empty array, a missing customer, both transfer directions, exclusion of unrelated activity and deterministic ordering with tied timestamps. |

The withdrawal and deposit concurrency tests call the service directly. The transfer and history tests use a real HTTP server on a random local port. A barrier coordinates request starts but cannot dictate the exact database execution order.

### Inspect a wallet manually

Replace 7 with a local customer ID. A left join keeps a wallet visible even before the first transaction. The direction column below is derived for debugging and is absent from the API response.

```sql
SELECT w.customer_id, w.id AS wallet_id, w.balance AS current_balance,
       t.id AS transaction_id, t.transaction_type, t.amount, t.status,
       CASE WHEN t.source_wallet_id = w.id THEN 'OUT'
            WHEN t.destination_wallet_id = w.id THEN 'IN' END AS direction,
       t.created_at
FROM wallet w
LEFT JOIN transactions t
  ON t.source_wallet_id = w.id OR t.destination_wallet_id = w.id
WHERE w.customer_id = 7
ORDER BY t.created_at DESC, t.id DESC;
```

The balance shown on every row is the wallet's current balance. It does not represent a running balance at the time of each event.

## 8. Current boundaries

- **Retries.** Two requests that represent the same intended payment can both succeed. Row locking preserves concurrent changes but cannot recognise a retry after a lost HTTP response. Idempotency remains future work.
- **Access control.** The local simulation accepts customer IDs supplied by the caller. It does not authenticate the caller or enforce wallet ownership. Keep it local.
- **History size.** The endpoint returns all matching rows. Pagination and indexes for the two wallet references should be evaluated with a realistic dataset.
- **Accounting.** V2 has one row per business operation. It does not enforce immutable double-entry postings or reconcile stored balances. Those goals are described in the [accounting notes](../../src/main/resources/notes/01-database-and-concurrency.md).

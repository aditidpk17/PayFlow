# PayFlow

PayFlow is a simulated INR wallet and payments backend for exploring how databases keep money movements consistent under concurrent requests and failures. It uses a Spring Boot modular monolith and PostgreSQL. It has no real banking integrations.

## Design documentation

- [Customer registration and wallet creation](docs/architecture/01-customer-registration.md) — API contract, database constraints, transaction flow and rollback experiment.
- [Wallet transactions and history](docs/architecture/02-wallet-transactions.md) — deposits, withdrawals, transfers, history queries and concurrency experiments.

## Run locally

Install JDK 21 and Docker with Compose v2. Start Docker and run the commands below from the directory containing [pom.xml](pom.xml). The Maven wrapper is included. PostgreSQL runs in Docker and the Java application runs on your host.

### 1. Start PostgreSQL and verify access

```sh
docker compose up -d --wait db
docker compose exec db psql -h 127.0.0.1 -U payflow -d payflow -W -c 'SELECT current_database(), current_user;'
```

```sh
docker compose exec db psql -U payflow -d payflow
```

At the psql prompt, run `\password payflow`, enter the intended password twice, then exit with `\q`. Repeat the TCP check.

### 3. Test and start the application

```sh
./mvnw test
./mvnw spring-boot:run
```

The context test uses the configured database. Keep PostgreSQL running and use a local development database. Once Spring Boot starts, check [Actuator health](http://localhost:8080/actuator/health) in your browser. Expect a status of `UP`.

Stop Spring Boot with Ctrl+C, then run `docker compose down`. The named volume retains the database between runs.

## Wallet behaviour

- Each customer has one INR wallet.
- Deposits, withdrawals and transfers update balances and save one completed transaction atomically.
- Transfers lock wallets in customer ID order. History queries use a separate lookup without a write lock.
- In the double-spending test, two ₹800 withdrawals compete for ₹1,000. One succeeds, one is rejected and ₹200 remains.

An immutable double-entry ledger and balance reconciliation are planned for a later milestone.

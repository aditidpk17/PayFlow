# PayFlow

PayFlow is a simulated INR wallet and payments backend for exploring how databases keep money movements consistent under concurrent requests and failures. It uses a Spring Boot modular monolith and PostgreSQL. It has no real banking integrations.

## Design documentation

- [Customer registration and wallet creation](docs/architecture/01-customer-registration.md) — API contract, database constraints, transaction flow and rollback experiment.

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

## Planned wallet rules

- Each customer has one INR wallet.
- A transfer records equal debits and credits in an immutable ledger.
- Stored balances and ledger entries change in the same database transaction.
- Concurrent withdrawals must never produce a negative balance.

A first concurrency experiment will start with ₹100 and submit two simultaneous ₹80 withdrawals. Exactly one should succeed. The final balance should be ₹20, and the ledger should show only the successful withdrawal.

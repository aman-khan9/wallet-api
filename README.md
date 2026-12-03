# Wallet service

A Spring Boot API for creating accounts, depositing and transferring paise, and reading balances.

## Run and test

Requires Java 17 or later. Run from the project root.

| Task | macOS / Linux | Windows |
| --- | --- | --- |
| Run | `./mvnw spring-boot:run` | `.\mvnw.cmd spring-boot:run` |
| Test | `./mvnw test` | `.\mvnw.cmd test` |

## Endpoints

The examples use account IDs 1 and 2. Run the create command twice and substitute the IDs returned by the API.

| Endpoint | Example |
| --- | --- |
| `POST /accounts` | `curl -X POST http://localhost:8080/accounts` |
| `POST /accounts/{id}/deposit` | `curl -X POST http://localhost:8080/accounts/1/deposit -H 'Content-Type: application/json' -d '{"amount":500}'` |
| `POST /transfers` | `curl -X POST http://localhost:8080/transfers -H 'Content-Type: application/json' -H 'Idempotency-Key: transfer-example-1' -d '{"fromId":1,"toId":2,"amount":300}'` |
| `GET /accounts/{id}` | `curl http://localhost:8080/accounts/1` |

## Design decisions

- Amounts and balances use Java `long` and SQL `BIGINT` in whole paise.
- The debit uses a conditional `UPDATE` with `balance >= amount` so concurrent transfers cannot overdraw an account.
- Debit and credit run in one transaction. Transfers update the lower account ID first to keep row lock acquisition in the same order.
- H2 stores data at `./data/wallet` relative to the launch directory. Tests use in-memory H2.
- Deposits and transfers accept an optional `Idempotency-Key`. The response and balance changes commit together. Retrying a successful request with the same key replays its response. Changing the request returns `422`. Refusals leave the key available for retry.

## What's done / what's not

- Done. All four endpoints, file persistence, idempotency, and integration tests for validation, rollback, replay, and concurrent transfers.
- Not included. Authentication or payment-provider integration.

To verify persistence, create an account and deposit 500 paise. Stop the app with Ctrl+C, restart it from the project root, and use the same account ID in the balance command. Confirm the balance is still 500 paise.

## What I'd change with more time

I'd add an append-only ledger table so every movement is auditable and balances can be reconciled against the ledger.

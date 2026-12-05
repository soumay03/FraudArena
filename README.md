# Fraud Arena

Fraud Arena is a Java 21 and Spring Boot backend for simulated account-to-account transfers. Every account uses the same simulated currency with two decimal places.

## Run the automated tests

Set `JAVA_HOME` to your JDK 21 installation. From the project root in PowerShell, run the Maven Wrapper.

```powershell
.\mvnw.cmd --version
.\mvnw.cmd clean verify
```

The tests exercise the HTTP API, JPA mappings, and database behavior with in-memory H2. They cover successful and declined transfers, validation, history, concurrent spending, duplicate requests, and rollback after a database failure. Supabase credentials are unnecessary for this command. Mockito is useful for isolating individual business rules. Keep integration tests for transactions and locking because those behaviors depend on the database.

If Maven cannot write to its default cache, run `.\mvnw.cmd '-Dmaven.repo.local=.maven-cache' clean verify`. The same option works with `spring-boot:run`. On macOS or Linux, use `./mvnw`.

## Set up Supabase

1. Open your Supabase project's **SQL Editor** and run [schema.sql](src/main/resources/schema.sql) once. It creates the `fraud_arena` schema, account and transfer tables, constraints, and indexes. The application validates its mappings at startup. The H2 test profile runs the same script automatically.
2. In the dashboard's **Connect** dialog, select **Session pooler** on port `5432`. Copy the exact pooler host and username shown. [Supabase connection guide](https://supabase.com/docs/guides/database/connecting-to-postgres)
3. If the project already has a root `.env`, fill in or check its existing values. Otherwise, create one with `Copy-Item .env.example .env`. Git ignores `.env`. You can also set the same variables in your shell or IDE, which take precedence.

   | Variable | Value |
   | --- | --- |
   | `FRAUD_ARENA_DB_URL` | `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require` |
   | `FRAUD_ARENA_DB_USERNAME` | The username shown in **Connect**, typically `postgres.<project-ref>` |
   | `FRAUD_ARENA_DB_PASSWORD` | Your Supabase project’s database password |

   Spring Boot reads `.env` as a Java properties file. Use unquoted `KEY=value` lines and write `\\` for a literal backslash.
4. From the project root, run `.\mvnw.cmd spring-boot:run`. Open `http://localhost:8080/actuator/health` and confirm HTTP `200` with status `UP`. Use `/api/health` for a basic application check.

## Try the API in Postman

Set a Postman variable named `baseUrl` to `http://localhost:8080`. For POST requests, select **Body → raw → JSON**.

### 1. Create two accounts

Send `POST {{baseUrl}}/api/accounts` twice with these bodies.

```json
{"ownerName":"Asha","openingBalance":1000.00}
```

```json
{"ownerName":"Ravi","openingBalance":100.00}
```

Each response is `201 Created` and includes `id`, `ownerName`, and `balance`. Save the returned IDs as the Postman variables `senderId` and `receiverId`.

### 2. Transfer money

Send `POST {{baseUrl}}/api/transfers`. Set `Idempotency-Key` to `cfe6771c-3114-4e33-bd91-4b00e2440340` in the **Headers** tab.

```text
{"senderId":{{senderId}},"receiverId":{{receiverId}},"amount":250.00}
```

Expect `201 Created` with `status: COMPLETED`, the transaction ID, and a UTC timestamp. Resend the same request and key. Expect `200 OK` and the same transaction ID. Reuse the key with a changed amount and expect `409 Conflict` with code `IDEMPOTENCY_KEY_CONFLICT`.

### 3. Check balances and history

| Request | Expected result |
| --- | --- |
| `GET {{baseUrl}}/api/accounts/{{senderId}}` | Balance `750.00` |
| `GET {{baseUrl}}/api/accounts/{{receiverId}}` | Balance `350.00` |
| `GET {{baseUrl}}/api/accounts/{{senderId}}/transactions?page=0&size=20` | One completed transaction after the transfer and its replay |

History includes incoming and outgoing transactions, newest first. The response contains `transactions`, `page`, `size`, `totalElements`, and `totalPages`. Page numbering starts at zero. The page size defaults to 20 and accepts 1–100.

### 4. Check failures

- Send a transfer of `800.00` with a new UUID key. Expect `409 Conflict`, `status: FAILED`, and `failureReason: INSUFFICIENT_FUNDS`. Verify the two balances and look for the failed entry in history. The same key replays this decline. Use a new key for a new attempt.
- Send a transfer with the sender as the receiver. Expect `400 Bad Request` with code `SELF_TRANSFER`.
- Try an amount of `1.001` or a missing `Idempotency-Key` for a `400`. Try a positive account ID that does not exist for a `404`.

After the checks, restart the app and fetch the same history from Supabase to confirm the data survives a restart.

## Design decisions

- **Feature-based layers.** The `account` module owns account creation and retrieval. The `transaction` module coordinates transfers and history. Controllers validate HTTP input and return DTOs. Services apply the rules and set transaction boundaries. Spring Data repositories handle persistence.
- **Atomic balance updates.** A transfer locks the two account rows in increasing ID order before reading or changing balances. Concurrent debits from the same account have to wait, and consistent lock ordering prevents opposite-direction transfers from acquiring those rows in reverse order. JPA tracks changes to both accounts, and one `@Transactional` method commits them with the transfer row. A database failure rolls the work back. [PostgreSQL row locking](https://www.postgresql.org/docs/current/explicit-locking.html)
- **Idempotency.** Each request carries a UUID. A database constraint makes the key unique per sender. The service checks that key while holding the sender's row lock, so a concurrent retry can return the committed outcome. Use a fresh key for each intended transfer.
- **Exact amounts and explicit outcomes.** Java uses `BigDecimal` and PostgreSQL uses `NUMERIC(19, 2)`. Validation rejects invalid amounts and the database enforces a nonnegative balance. History records `COMPLETED` transfers and business declines as `FAILED`. Validation errors, missing accounts, and self-transfers are rejected before a history entry is saved.

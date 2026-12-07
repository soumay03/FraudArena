# Fraud Arena

Fraud Arena is a Java 21 and Spring Boot backend for simulated account-to-account transfers with rule-based fraud scoring. Every account uses the same simulated currency with two decimal places.

## Run the automated tests

Set `JAVA_HOME` to your JDK 21 installation. From the project root in PowerShell, run the Maven Wrapper.

```powershell
.\mvnw.cmd --version
.\mvnw.cmd clean verify
```

Plain JUnit tests exercise the fraud rules and decision thresholds. The H2 integration tests cover the database migration, stored decisions, pending and blocked attempts, concurrent transfers, duplicate requests, and rollback. The test profile applies the baseline and migration scripts automatically. Supabase credentials are unnecessary for this command.

If Maven cannot write to its default cache, run `.\mvnw.cmd '-Dmaven.repo.local=.maven-cache' clean verify`. The same option works with `spring-boot:run`. On macOS or Linux, use `./mvnw`.

## Set up Supabase

1. In your Supabase project's **SQL Editor**, run the entire [fraud detection migration](src/main/resources/db/migrations/V002__fraud_detection.sql) before starting this version of the app. For a fresh database, run [schema.sql](src/main/resources/schema.sql) first. The migration keeps existing balances and transfer history. Existing transfers have an empty fraud decision because they predate scoring. The application validates its mappings at startup.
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

## Try fraud decisions in Postman

Create a fresh sender with an opening balance of `30000.00` and a fresh receiver with an opening balance of `0.00`. Update `senderId` and `receiverId` in Postman. Send the following request to `POST {{baseUrl}}/api/transfers` and use a fresh UUID in `Idempotency-Key` for each new transfer.

```text
{"senderId":{{senderId}},"receiverId":{{receiverId}},"amount":5.00,"deviceId":"demo-phone-a"}
```

Send these requests in order using the same two accounts.

| Amount | Device ID | Expected fraud decision | HTTP and transfer status |
| --- | --- | --- | --- |
| `5.00` | `demo-phone-a` | `ALLOW`, score 0 | `201 COMPLETED` |
| `10000.00` | `demo-phone-a` | `CHALLENGE`, score 40 from `AMOUNT` | `202 PENDING` |
| `10000.00` | `demo-phone-b` | `BLOCK`, score 70 from `AMOUNT` and `DEVICE` | `403 BLOCKED` |

Fetch both balances and the sender's history. The balances should be `29995.00` and `5.00`, and history should show all three attempts. Each scored transfer includes `fraudDecision` with `outcome`, `score`, and `triggeredRules`. Each triggered rule includes `ruleId`, `points`, and `explanation`.

To verify idempotency, resend the same body and key for the pending and blocked attempts. Each replay returns the original outcome and transfer ID, and history still has three entries. Changing the device ID while keeping the same key returns `409 IDEMPOTENCY_KEY_CONFLICT`. A pending transfer reserves no funds and stays pending until a challenge-resolution feature is added.

To verify velocity, use a new funded sender and send six small outgoing transfers within five minutes using six different keys. The first five should complete. The sixth should return `202 PENDING` with `VELOCITY` and 50 points. Replays do not count as new attempts.

## Fraud configuration

The following defaults are in [application.properties](src/main/resources/application.properties). To tune them for a demo, override the properties in your environment or IDE, then restart the application.

| Property | Default |
| --- | --- |
| `fraud.challenge-threshold` | `30` |
| `fraud.block-threshold` | `70` |
| `fraud.amount.threshold` | `10000.00` |
| `fraud.amount.points` | `40` |
| `fraud.velocity.window` | `5m` |
| `fraud.velocity.attempt-threshold` | `6` |
| `fraud.velocity.points` | `50` |
| `fraud.device.points` | `30` |

Each threshold is inclusive. Velocity counts the current attempt and previously recorded outgoing attempts in the window, including pending, blocked, and declined transfers. `deviceId` is an optional, case-sensitive simulated identifier. It starts with a letter or digit and can contain letters, digits, periods, underscores, colons, or hyphens, up to 100 characters. Missing device data contributes zero points. Only completed outgoing transfers with a device ID establish familiarity.

## Design decisions

- **Feature-based layers.** The `account` module owns account creation and retrieval. The `transaction` module coordinates transfers and history. Controllers validate HTTP input and return DTOs. Services apply the rules and set transaction boundaries. Spring Data repositories handle persistence.
- **Strategy pattern.** Each fraud rule scores a single signal from the amount and the account context. Spring supplies the rules to `FraudEngine`. The engine sums their points and maps the score to a decision. Adding a rule requires a new strategy implementation and its tests.
- **Atomic scoring and balance updates.** A transfer locks both account rows in ascending ID order. The service reads recent attempts and device history under the sender lock so concurrent requests see prior committed attempts. One `@Transactional` method commits the transfer, fraud decision, triggered rules, and any balance updates. [PostgreSQL row locking](https://www.postgresql.org/docs/current/explicit-locking.html)
- **Idempotency.** The database makes each UUID key unique per sender. The service checks the key before scoring so a replay sees the original decision even after device history or configuration changes. Use a fresh key for each intended transfer.
- **Decision and transfer status.** `ALLOW` permits the existing balance checks to run, so it can result in `COMPLETED` or `FAILED`. `CHALLENGE` maps to `PENDING` and `BLOCK` maps to `BLOCKED`. The latter two persist their explanations while leaving both balances unchanged.

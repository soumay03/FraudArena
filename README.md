# Fraud Arena

Fraud Arena is a Java 21 and Spring Boot backend for running synthetic fraud simulations. It uses fictional accounts, virtual balances, and a single PostgreSQL ledger. Use Swagger UI or Postman to run a scenario, review challenged transfers, and see where the rules flag legitimate activity or miss synthetic fraud.

## Run against Supabase

1. In Supabase, open **Connect → Session pooler** on port `5432`. Copy the pooler host and the full `postgres.<project-ref>` username into a root `.env` using [.env.example](.env.example). The JDBC URL uses `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require`. Put the database password in `FRAUD_ARENA_DB_PASSWORD` without URL encoding. The `postgres` profile loads `.env` as a Java properties file, so use unquoted values, escape literal backslashes, and remove any accidental trailing spaces or tabs. Spring preserves trailing whitespace in the password. [Supabase connection guide](https://supabase.com/docs/guides/database/connecting-to-postgres)
2. Set the API passwords for the roles you want to enable. If you already have a `.env`, add the new keys to it. Shell or IDE environment variables can supply the same values. The application keeps API passwords and database credentials on the server.
3. Start with Java 21 and run `.\mvnw.cmd spring-boot:run`. Flyway creates or upgrades the dedicated `fraud_arena` schema before JPA validates it. The database principal needs DDL permissions for that schema during migration.
4. Open [Swagger UI](http://localhost:8080/swagger-ui.html) and use **Authorize** with HTTP Basic credentials. Postman uses the same credentials and **Body → raw → JSON** for POST requests. [Application health](http://localhost:8080/actuator/health)

If you previously created `fraud_arena.accounts` and `fraud_arena.transfers` using the manual SQL instructions, set `FRAUD_ARENA_BASELINE_EXISTING=true` for the first Flyway run. Verify the connection points to the intended project's existing schema beforehand and remove the flag after the upgrade succeeds. V002 can run against databases where it was applied manually. V003 keeps balances and idempotency keys, imports one audit entry per existing transfer, caps old scores above 100, and gives older pending challenges a deadline of 15 minutes after their creation. Accounts created before authentication are accessible to `admin`. [Flyway baseline behavior](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-baseline-on-migrate-setting)

| Username | Password variable | Access |
| --- | --- | --- |
| `operator` | `FRAUD_ARENA_OPERATOR_PASSWORD` | Own simulations, evaluation reports, and simulated verification |
| `reviewer` | `FRAUD_ARENA_REVIEWER_PASSWORD` | Direct review queue and simulation transfer review |
| `user` | `FRAUD_ARENA_USER_PASSWORD` | Own direct accounts, outgoing transfers, history, and verification |
| `admin` | `FRAUD_ARENA_ADMIN_PASSWORD` | All operations, including access to legacy direct accounts |

A blank password disables that principal. Passwords are BCrypt-hashed at startup. The server binds to loopback by default. For a remote deployment, set `FRAUD_ARENA_BIND_ADDRESS` as appropriate and serve the API over HTTPS. For a separate browser client, set `FRAUD_ARENA_ALLOWED_ORIGINS` to its exact origins. Keep `.env` and database credentials on the backend.

## Run a simulation

Authenticate as `operator` and send `POST /api/simulations`. Save the returned `id`.

```json
{
  "name": "Fraud Arena demo",
  "seed": 42,
  "difficulty": "NORMAL",
  "ticksPerSecond": 2,
  "maxTicks": 60,
  "population": [
    {"profile": "SPEEDSTER", "count": 2, "frequency": 35, "intensity": 2},
    {"profile": "CIRCULAR", "count": 1},
    {"profile": "OCCASIONAL_HIGH_VALUE", "count": 1, "difficulty": "HARD"},
    {"profile": "REGULAR_SHOPPER", "count": 3}
  ]
}
```

Send `POST /api/simulations/{id}/commands` with an action such as `{"action":"START"}`. The command endpoint also accepts `PAUSE`, `RESUME`, `STOP`, and `RESET`. Change the target speed with `{"action":"SET_SPEED","ticksPerSecond":5}`. RESET is available after stopping or completing a run. It returns a new READY session with the copied configuration and fresh accounts. The original remains accessible through history. Running sessions continue from their committed tick when the application restarts.

| Request | Result |
| --- | --- |
| `GET /api/simulations?status=COMPLETED&page=0&size=20` | Filtered session history |
| `GET /api/simulations/{id}` | Lifecycle status and current tick |
| `GET /api/simulations/{id}/accounts` | Fictional balances in the session |
| `GET /api/simulations/{id}/transfers?status=PENDING&page=0&size=20` | Transfer history filtered by settlement state |
| `GET /api/simulations/{id}/report` | Decision counts, precision, recall, false-positive rate, outcomes by bot, and rule hit counts |

Omitting `population` creates one bot of each of the 17 profiles. The synthetic fraud profiles are `SPEEDSTER`, `HIGH_VALUE`, `ACCOUNT_TAKEOVER`, `CARD_TESTING`, `MONEY_MULE`, `CIRCULAR`, `STRUCTURING`, `DORMANT`, and `COORDINATED`. The legitimate profiles are `REGULAR_SHOPPER`, `HIGH_INCOME`, `FREQUENT_SHOPPER`, `BUSINESS`, `SALARY_RECIPIENT`, `OCCASIONAL_HIGH_VALUE`, `NEW_CUSTOMER`, and `INFREQUENT_USER`. Frequency is the chance of an action each tick after any required warmup (1–100 percent). Intensity scales the synthetic amount (1–5). Each profile can override the session's `EASY`, `NORMAL`, or `HARD` difficulty. A session supports up to 40 bots, 1,000 ticks, and a target speed of 1–10 ticks per second.

For a reproducible comparison, run the same seed, ordered population, difficulty, and fraud configuration without manual intervention. Bot activity and risk evaluation use a virtual clock. Verification, manual actions, and challenge expiry use a wall clock, so the final settlement statuses can differ when review timing differs. Metrics treat CHALLENGE and BLOCK as flagged and use the initial decision. A ratio with no denominator is returned as `null`.

## Try a direct transfer and review

1. As `user`, create two accounts using `POST /api/accounts`. Use `{"ownerName":"Asha","openingBalance":30000.00}` and `{"ownerName":"Ravi","openingBalance":0.00}`. Save both IDs.
2. Send `POST /api/transfers` with `{"senderId":1,"receiverId":2,"amount":10000.00,"deviceId":"demo-phone","locationCode":"REGION_A"}`, substituting the account IDs. Set the `Idempotency-Key` header to a fresh UUID. With the default rules and fresh accounts, this returns HTTP 202, `PENDING`, and a score of 40. Record the transfer ID.
3. As the sender, send `POST /api/transfers/{id}/verify` with `{"passed":true}`. This simulates a passed verification.
4. As `reviewer`, send `POST /api/transfers/{id}/review` with `{"decision":"APPROVE","reason":"Fictional verification reviewed"}`. To reject a pending transfer, send `REJECT` with a reason. The review queue is `GET /api/transfers?status=PENDING`.
5. Check `GET /api/transfers/{id}/audit`, `GET /api/accounts/{accountId}`, and the paginated `GET /api/accounts/{accountId}/transactions`. Resubmitting the original request and UUID returns the same transfer ID and risk assessment, with its current settlement status. Changing the payload while reusing the key yields HTTP 409.

For simulation transfers, use the same verify, review, and audit endpoints under `/api/simulations/{simulationId}/transfers/{transferId}`. The operator verifies and the reviewer acts on the queue.

| Score | Decision | Effect |
| --- | --- | --- |
| 0–39 | ALLOW | Executes atomically if funds and receiver capacity permit |
| 40–69 | CHALLENGE | Leaves balances untouched pending successful verification and approval |
| 70–100 | BLOCK | Records the blocked attempt and its reasons with no balance change |

A challenge holds no funds. Approval rechecks the deadline and current account balances under lock. A verification failure or reviewer rejection closes the challenge as REJECTED. Pending challenges expire after `arena.review.ttl` (15 minutes by default).

## Rule configuration

Override the inclusive thresholds in [application.properties](src/main/resources/application.properties) or through Spring Boot configuration. Use `fraud.weights[LOCATION]=0` to deactivate a rule or any value from 1 to 100 to replace its point contribution. Rule hits show the applied points and an explanation. The cumulative score is capped at 100.

| Rule | Default points |
| --- | --- |
| AMOUNT | 40 for amounts of 10,000 or more |
| VELOCITY | 50 beginning with the sixth attempt within five virtual or wall-clock minutes |
| DEVICE, LOCATION | 30, 25 for a departure from the completed-transfer baseline |
| FAILED_ATTEMPTS, DUPLICATE | 30, 20 |
| RELATIONSHIP, CIRCULAR, COORDINATION | 25, 45, 45 |
| NEW_ACCOUNT, DORMANCY | 25, 45 |
| SPENDING, BEHAVIOR, TIMING | 25, 20, 15 |

## Architecture and verification

- The bot strategy layer produces transfer requests using seeded random number generators. Workers plan bot actions concurrently. A transaction applies one session tick in stable order and commits balances, outcomes, audit entries, evaluation labels, and the session cursor together.
- The transfer service uses the same balance checks for immediate settlement and approvals. It locks the account rows in ascending ID order. A separate lock on the pending transfer protects against duplicate approvals and expiry races.
- The `RiskAssessment` interface takes monetary amounts and observable account signals. Simulation labels live in the evaluation ledger and are read only by reporting. Future models can implement the same assessment interface.
- Spring Security applies role and ownership checks. The direct endpoints exclude simulation accounts, and simulation endpoints check the session scope. PostgreSQL foreign keys bind simulation transfers to accounts in that session.

Run the suite using Java 21.

```powershell
.\mvnw.cmd '-Dmaven.repo.local=.maven-cache' --no-transfer-progress clean verify
```

The default test profile uses H2 and exercises Flyway migrations, transfer concurrency and rollback, challenge resolution, seeded replay, fraud rule scoring, and role and session boundaries. The Supabase connection uses the separate PostgreSQL profile.

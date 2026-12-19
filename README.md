# Fraud Arena

Fraud Arena is a full-stack fraud simulation and review system. React reads the Spring Boot API, which records fictional transfers in PostgreSQL. Each simulation has its own accounts, bot population, risk policy, evaluation labels, and history. The same ledger handles API-submitted transfers and simulated transfers.

## Run locally

You need Java 21, Node.js with npm, and a PostgreSQL database. Run the commands from the repository root. On Windows, set `JAVA_HOME` to your JDK 21 installation if another Java version is the default.

1. Copy `.env.example` to `.env` if you need a new configuration.
2. For Supabase, open **Connect → Session pooler**, copy its host, port and full username, and use the database password. A typical JDBC URL is `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require`. Supply `FRAUD_ARENA_DB_URL`, `FRAUD_ARENA_DB_USERNAME` and `FRAUD_ARENA_DB_PASSWORD`. For local PostgreSQL, create a database such as `fraud_arena_dev` and use `jdbc:postgresql://127.0.0.1:5432/fraud_arena_dev` with its credentials. The migration user needs permission to create and alter the `fraud_arena` schema. [Supabase connection guide](https://supabase.com/docs/guides/database/connecting-to-postgres)
3. The backend reads the root `.env` as Java properties. Use unquoted values, escape literal backslashes, and avoid accidental trailing whitespace. [Configuration example](.env.example)
4. Build the dashboard once and rebuild it when you change the frontend. Start the backend from the current source.

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run build
node scripts/start-local.mjs
```

The Windows launcher uses the existing Maven cache and starts Spring Boot without packaging a JAR or compiling tests. Running it twice reuses the server on that port. If another application is using port 8080, run `node scripts/start-local.mjs 8081` and open `http://127.0.0.1:8081/`. On macOS and Linux, use `./mvnw spring-boot:run`.

In IntelliJ, use the project's **Fraud Arena** run configuration. Use **Rerun** in that configuration to replace its current instance on port 8080.

To package a fresh JAR for distribution, run `.\mvnw.cmd '-Dmaven.repo.local=.maven-cache' --no-transfer-progress clean verify` after building the dashboard.

Open the local dashboard to go straight to **Live Fraud Arena**. New databases start with an empty simulation history. **Create a simulation** saves a READY session. **Advance one tick** runs one deterministic simulation step. **Start simulation** or **Resume simulation** enables automatic ticks. The backend also provides Swagger and health endpoints. [Dashboard](http://127.0.0.1:8080/) · [Swagger UI](http://127.0.0.1:8080/swagger-ui.html) · [Database and application health](http://127.0.0.1:8080/actuator/health)

For frontend development, keep Spring Boot running and use the command below in another terminal. Vite proxies `/api` to `127.0.0.1:8080`. Set `FRAUD_ARENA_API_PROXY` in the Vite terminal if the backend uses another port. The packaged app serves both the API and the dashboard from one origin. [Development dashboard](http://127.0.0.1:5173/)

```powershell
npm.cmd --prefix frontend run dev
```

### Existing databases

Flyway migrates new databases automatically. For an existing, manually installed V001/V002 schema with no Flyway history, confirm the target, then set `FRAUD_ARENA_BASELINE_EXISTING=true` **only for the first startup**. This records V001 as the baseline and applies the subsequent migrations. Remove the override after that startup. Existing legacy accounts belong to the admin's access scope. Old pending challenges receive a deadline and can expire when the scheduler starts. A database already at V004 uses the normal startup command. [Flyway baseline behavior](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-baseline-on-migrate-setting)

## Dashboard and access

| Screen | Backend behavior |
| --- | --- |
| Live Fraud Arena | Controls the selected simulation and displays decision totals, activity charts, evaluation metrics, active bots, and fraud alerts. Exports session transfers as CSV. |
| Fraud investigation | Shows challenged transfers with pending and resolved filters. Open a case to see rule hits, the evaluation label, and the audit trail. Operators record verification. Reviewers supply a reason and approve verified transfers or reject pending ones. |
| Review centre | Shows all transaction attempts as cards with the original fraud decision and current settlement status. Filter by decision or search by transfer, account, or device. Open a transfer for account balances, risk signals, audit history, and related activity. |
| Bot management | Enables or disables individual bot slots, saves difficulty and chance per tick, and shows each bot's allowed, challenged, and blocked attempts. Settings and metrics belong to the selected session. |
| Detection engine | Edits weights for 14 rules and the two score thresholds. Restoring defaults loads the server's configured defaults into the editor. Saving applies them to future assessments. |
| Simulation Center | Creates 20-tick sessions with Easy, Normal, or Hard bot presets and a requested speed of 1–20 ticks per second. Lists and filters saved sessions, opens past investigations, compares accuracy and recall, and exports the session's transfer ledger as CSV. |

The local dashboard can manage all saved simulations and records new review actions as `local-workspace`. Keep the server bound to loopback for this single-user workflow. Database credentials stay in Spring Boot.

### Optional API credentials

Direct account and transfer APIs, and authenticated integrations using simulation endpoints, still accept configured HTTP Basic principals. A blank password disables that principal. Use HTTPS for an independently hosted API client and configure allowed browser origins with `FRAUD_ARENA_ALLOWED_ORIGINS` as needed.

| Username | Server password variable | Permissions |
| --- | --- | --- |
| `operator` | `FRAUD_ARENA_OPERATOR_PASSWORD` | Own sessions, simulation configuration and verification, reports and exports, own direct accounts and transfers |
| `reviewer` | `FRAUD_ARENA_REVIEWER_PASSWORD` | Review operational data across sessions and settle challenges, including the direct review queue |
| `admin` | `FRAUD_ARENA_ADMIN_PASSWORD` | All workflows, including legacy direct accounts |
| `user` | `FRAUD_ARENA_USER_PASSWORD` | Direct account, transfer, history and verification APIs |

### Rules and populations

The defaults can be changed in Spring configuration. A session snapshots the effective weights and thresholds when it is created. A zero weight disables a rule. The recorded hits on each transfer retain the points used at decision time. [Server defaults](src/main/resources/application.properties)

| Rules | Default points |
| --- | --- |
| Amount, velocity, device, location | 40, 50, 30, 25 |
| Failed attempts, duplicate, relationship | 30, 20, 25 |
| Circular movement, coordination | 45, 45 |
| New account, dormancy | 25, 45 |
| Spending, behavior, timing | 25, 20, 15 |

The nine synthetic fraud profiles are `SPEEDSTER`, `HIGH_VALUE`, `ACCOUNT_TAKEOVER`, `CARD_TESTING`, `MONEY_MULE`, `CIRCULAR`, `STRUCTURING`, `DORMANT`, and `COORDINATED`. The eight legitimate profiles are `REGULAR_SHOPPER`, `HIGH_INCOME`, `FREQUENT_SHOPPER`, `BUSINESS`, `SALARY_RECIPIENT`, `OCCASIONAL_HIGH_VALUE`, `NEW_CUSTOMER`, and `INFREQUENT_USER`. The default 20-tick dashboard run generates 100 attempts from `HIGH_VALUE`, `ACCOUNT_TAKEOVER`, `REGULAR_SHOPPER`, `HIGH_INCOME`, and `BUSINESS`. Enable other profiles in Bot Management or supply an explicit API population for a custom run.

## System architecture and data flow

```mermaid
flowchart LR
    UI[React dashboard] -->|Local HTTP| API[Spring Security and controllers]
    API -->|Create, configure, command| Session[Simulation service]
    Session --> Worker[Tick worker and bot strategies]
    Worker --> Transfer[Transfer service]
    API -->|Direct transfer| Transfer
    Transfer -->|Observable account history| Engine[Fraud engine]
    Engine -->|Decision, points, reasons| Transfer
    Transfer --> DB[(PostgreSQL ledger)]
    Worker -->|Ground truth and tick cursor| DB
    API --> Review[Verification and review]
    Review -->|Lock and settle| DB
    API --> Report[Report and CSV services]
    Report -->|Read labels and current settlement| DB
```

1. Creating a session provisions separate fictional accounts and wallets and saves its initial policy. The selected difficulty configures the initial bot lineup and behavior. Easy enables one fraud profile, Normal enables two, and Hard enables four. The 17 profiles include everyday shoppers, payroll recipients, high-value spenders and simulated fraud patterns. A takeover bot's warmup transfer is labeled legitimate.
2. The tick worker locks the session, plans independent bot actions concurrently, and submits the results in stable slot order. Each attempt gets a deterministic idempotency key and a virtual timestamp. A tick commits the ledger entries, evaluation labels and updated cursor together.
3. The transfer service locks the sender and recipient in ascending account-ID order. It looks up the sender's idempotency key under that lock. A matching retry returns the original decision and current settlement. Reusing a key with a changed payload returns HTTP 409.
4. The fraud engine scores observable account and transaction signals, records triggered rules and points, and caps the score at 100. Default thresholds are 40 for CHALLENGE and 70 for BLOCK, both inclusive. ALLOW executes the funds and capacity checks. BLOCK records the attempt. CHALLENGE leaves the balances untouched and creates a pending review.
5. Approval locks the pending transfer, rechecks successful verification, the deadline, funds, and receiver capacity, then atomically debits and credits the accounts. A concurrent approval or expiry cannot settle it a second time.
6. The report reads the labeled attempts and settlement states in a repeatable-read transaction. Counts, amounts, and per-bot breakdowns share one database snapshot. The dashboard polls the API, and the CSV endpoint streams the full ledger in ordinal order.

## Performance evaluation

The evaluation unit is one labeled simulation attempt. A positive prediction means the fraud gate ultimately stopped it. The dashboard displays monetary values in simulated US dollars.

| Final treatment | Labeled fraud | Labeled legitimate | Money |
| --- | --- | --- | --- |
| BLOCKED, REJECTED, or EXPIRED | True positive | False positive | A stopped fraud attempt contributes its face amount to prevented fraud |
| COMPLETED, including approved challenges | False negative | True negative | Completed fraud contributes the amount actually settled to fraud loss |
| FAILED after an allow or approval | False negative | True negative | Settlement refused funds or receiver capacity. No money moved. |
| PENDING, including verified challenges awaiting review | Tracked separately | Tracked separately | Excluded from the confusion matrix, fraud loss, and prevented amount |

An expired or rejected **legitimate** challenge costs the defender a false positive. A fraudulent challenge approved by a reviewer costs a false negative. The initial decision remains visible in both cases. The four confusion-matrix counts plus pending challenges equal all labeled attempts.

| Metric | Calculation |
| --- | --- |
| Precision | TP / (TP + FP) |
| Recall | TP / (TP + FN) |
| F1 | 2TP / (2TP + FP + FN) |
| Detection accuracy | (TP + TN) / finalized attempts |
| False positive rate | FP / (FP + TN) |
| Balanced score, 0–100 | 50 × (recall + TN / (TN + FP)) |
| Average decision latency, ms | Sum of measured nanoseconds / measured attempts / 1,000,000 |

A zero denominator returns JSON `null`, displayed as a dash. The balanced score requires at least one finalized example of each class. For example, allowing all 999 legitimate attempts and missing the only fraud gives **99.9% accuracy and a balanced score of 50**. Latency uses a monotonic clock around history lookup and rule evaluation on the first assessment. Settlement, network time, reviewer wait time, and replays do not add latency samples. Historical assessments with no timing measurement are excluded from the average. Rule-level rates use individual rule hits and the ground-truth population, including pending attempts.

## Database schema

| Migration | Tables and changes |
| --- | --- |
| V001 | `accounts` and `transfers`, fixed-scale money, positive amounts, nonnegative balances, account foreign keys, and a unique sender/idempotency-key constraint. |
| V002 | Initial fraud outcome, risk score and device fields. `transfer_rule_hits` stores the points and explanation for each triggered rule. |
| V003 | `simulations`, `simulation_bots`, `simulation_wallets`, `simulation_attempts`, and `transfer_audit`. Adds ownership, session scope, composite foreign keys, challenge expiry and verification metadata. Imports an audit event for each pre-existing transfer. |
| **V004** | Adds `decision_latency_nanos`, `challenge_threshold`, and `block_threshold` to transfers. Adds session thresholds, `simulation_rule_weights`, and the bot `enabled` flag. Checks validate threshold pairs, weights and nonnegative latency. Historical measurements stay nullable. |

There are no stored dashboard totals to synchronize. Balances, assessment evidence, evaluation labels, and audit records each have a distinct owner in the schema. [Versioned SQL](src/main/resources/db/migrations)

## API endpoint summary

All simulation paths below use `/api/simulations/{id}` as their session prefix. Paginated lists use zero-based `page` and `size` from 1 to 100.

| Method and path | Purpose |
| --- | --- |
| `GET /api/health`, `GET /actuator/health` | API liveness and application/database health |
| `GET /api/me` | Authenticated username and roles |
| `POST /api/simulations`, `GET /api/simulations` | Create a session or list visible sessions, optionally filtered by status |
| `GET {prefix}`, `GET {prefix}/accounts` | Session state and scoped accounts with balances |
| `POST {prefix}/commands` | START, PAUSE, RESUME, STOP, RESET, SET_SPEED, or STEP |
| `POST {prefix}/delete` | Permanently delete a session and its simulation data |
| `GET {prefix}/settings` | Current session policy, bot slots, and defaults for both |
| `POST {prefix}/settings/risk`, `POST {prefix}/settings/bots/{slot}` | Save all weights and both thresholds, or update one bot's settings |
| `POST {prefix}/settings/bots` | Save changes to multiple bot slots in one transaction |
| `GET {prefix}/transfers` | Paginated history with optional `status`, `decision`, `flagged`, `resolved`, `search`, `accountId`, or `relatedTo` |
| `GET {prefix}/transfers/{transferId}` | Recorded decision, rule hits, timing and settlement |
| `POST {prefix}/transfers/{transferId}/verify`, `POST …/review`, `GET …/audit` | Verify, approve or reject, and inspect audit events |
| `GET {prefix}/transfers/{transferId}/label` | Restricted ground-truth label and originating profile |
| `GET {prefix}/report`, `GET {prefix}/report.csv` | JSON metrics, rule and bot breakdowns, tick volumes, or full transfer-level CSV |
| `POST /api/accounts`, `GET /api/accounts/{accountId}`, `GET /api/accounts/{accountId}/transactions` | Create a direct account, read its balance or list its history |
| `POST /api/transfers`, `GET /api/transfers?status=PENDING` | Submit a direct transfer with a UUID `Idempotency-Key`, or read the direct review queue |
| `POST /api/transfers/{id}/verify`, `POST …/review`, `GET …/audit` | Direct-transfer verification, settlement and audit |

### Repeatable demo in Swagger or Postman

On the local server, send this JSON to `POST /api/simulations`. The two profiles always act on their first tick. With the default risk policy, the high-value transfer is challenged and the regular shopper's transfer settles. Omit `maxTicks` to use the default duration of 20 ticks.

```json
{
  "name": "Interview walkthrough",
  "difficulty": "NORMAL",
  "ticksPerSecond": 2,
  "maxTicks": 3,
  "population": [
    {"profile": "HIGH_VALUE", "count": 1, "frequency": 100},
    {"profile": "REGULAR_SHOPPER", "count": 1, "frequency": 100}
  ]
}
```

1. Use the returned session ID and post `{"action":"STEP"}` to its `/commands` endpoint. STEP works in READY or PAUSED. A completed or stopped run can be RESET into a new READY session with copied settings and fresh accounts.
2. Open its `/report`. Expect two attempts, one pending challenge, and one true negative. Open `/transfers?status=PENDING` and save the transfer ID.
3. Post `{"passed":true}` to the transfer's `/verify` endpoint. Its balance and pending count stay the same.
4. Post `{"decision":"REJECT","reason":"Reviewed high-value attempt"}` to its `/review` endpoint, then read the report again. The pending count drops to zero, true positives rise to one, and prevented fraud increases by the transfer amount. The audit shows each action.

For a direct transfer, create two accounts with `{"ownerName":"Asha","openingBalance":30000.00}` and `{"ownerName":"Ravi","openingBalance":0.00}`. Submit `{"senderId":1,"receiverId":2,"amount":10000.00,"deviceId":"demo-phone","locationCode":"REGION_A"}` using their returned IDs and a fresh UUID in the **Idempotency-Key** header. With fresh accounts and default rules the initial result is HTTP 202/PENDING. Resending the same request and key returns the original assessment. Direct transfers have no simulation ground truth.

## Project structure

```text
frontend/
  src/
    App.tsx                 Workspace navigation and selected session
    api.ts                  HTTP client, refresh, cancellation and errors
    simulation.ts           API types and display formatting
    pages/                  Live arena, investigation, review, settings and history
    components/             Shared data tables, controls and charts' surrounding panels
  tests/workspace.spec.ts   Browser tests against a running backend
src/main/java/com/fraudarena/
  FraudArenaApplication.java  Spring Boot entry point
  account/                  Accounts, ownership checks and balance access
  transaction/              Transfer ledger, idempotency, assessment context, reviews and audit
  fraud/                    Observable signals, rule evaluation, weights and thresholds
  simulation/               Session lifecycle, bot planners, reporting and CSV export
  security/                 Authentication, roles, CORS and current identity
  common/, health/          Money constraints, HTTP errors and health endpoint
src/main/resources/
  application*.properties   Runtime, database and security configuration
  db/migrations/            V001–V004
src/test/java/com/fraudarena/    JUnit 5 unit, HTTP, database and migration tests
scripts/test-postgres.ps1       Disposable PostgreSQL verification with Docker
pom.xml                        Java 21 build and dashboard packaging
```

## Testing

The Maven suite uses JUnit Jupiter 5, Mockito, real Spring Boot HTTP servers on ephemeral loopback ports, Flyway, and JDBC assertions. It covers every detection rule, score boundaries and caps, all 17 bot profiles, legitimate traffic, idempotent retries, opposite-direction transfers, overdrafts, rollback, verification, review races and expiry, session lifecycle, policy isolation, CSV, authorization, and database constraints.

- **H2.** The local build command above runs all backend tests with H2 in PostgreSQL mode.
- **PostgreSQL.** With Docker running, execute `.\scripts\test-postgres.ps1` in PowerShell. The script creates a disposable PostgreSQL container with separate application and legacy-upgrade databases, runs the same suite, and stops the container. An existing disposable PostgreSQL server also works. Set `ARENA_TEST_DB_URL`, `ARENA_TEST_LEGACY_DB_URL`, `ARENA_TEST_DB_USERNAME` and `ARENA_TEST_DB_PASSWORD` before `mvnw verify`. Use a fresh legacy database for each run. The tests write data and exercise constraint violations.
- **Browser.** Start the packaged app or Vite against a disposable loopback backend. Set `ARENA_E2E_URL` to its frontend origin. From `frontend`, run `npx.cmd playwright install chromium` once and then `npm.cmd run test:e2e`. On Windows with Edge installed, setting `ARENA_BROWSER_CHANNEL=msedge` uses that browser. The suite checks direct entry and bookmarked pages, creates a session, saves settings, advances a tick, verifies and approves a challenge, inspects the audit, downloads CSV, and checks persistence after reload.

### Verification results

Verified on December 9, 2026 with Java 21.0.10.

| Run | Result |
| --- | --- |
| JUnit 5 / Mockito with H2 | 70 passed, 0 failed, 0 skipped |
| Same suite with PostgreSQL 17.6, including migration from a populated legacy database | 70 passed, 0 failed, 0 skipped |
| TypeScript type check and Vite production build | Passed |
| Playwright via the Vite development proxy | 3 passed |
| Playwright with Spring serving the built frontend | 3 passed |
| Read-only browser sign-in and dashboard check on the packaged app connected to Supabase PostgreSQL 17.12 | 1 passed |

The PostgreSQL tests ran against an isolated native server. Browser writes used a disposable database. The hosted verification checked Flyway through V004, application health, authenticated history, and a legacy account balance against direct database reads. Wait for application health to report UP before running the browser suite. To check direct dashboard entry without creating a simulation, use `npm.cmd run test:e2e -- --grep @read-only`.

## Interview notes and limitations

- **Idempotency vs concurrency.** The key makes a logical retry identifiable. Ordered row locks serialize competing balance updates. The database uniqueness constraint supplies a final invariant. A database error rolls back both balances and the ledger write.
- **Assessment vs settlement.** A fraud decision is immutable evidence. A challenge can later pass, fail, expire, be rejected, or fail at settlement. Account balances change only after successful settlement.
- **Label leakage.** The detector receives amounts and observable account history. Ground truth is written to the evaluation ledger after assessment and is available to authorized reporting. A bot profile can produce both legitimate and fraudulent events.
- **Two clocks.** Reset copies the session's latest settings and reproduces bot activity when interventions match. Bot activity uses a virtual clock. Wall-clock review, expiry and latency can differ between runs.
- **Financial interpretation.** Fraud loss is settled fictional money. Prevented fraud is the face amount stopped by the fraud gate. It is an estimate of exposure and includes expired challenges. High precision with low recall can still leave substantial losses.
- **Operating limits.** This is a synthetic, single-currency, rule-based simulator. Ground-truth performance describes these bots and settings. The target tick rate is best effort, especially when the database is remote. The API supports 40 bots, up to 1,000 total ticks, and 1–20 requested ticks per second. Dashboard updates use HTTP polling. Large exports hold a read transaction while streaming.
- **Identity and history.** The four configured application principals suit a local demo. A deployment with individual analysts would need per-person identity and HTTPS. Legacy transfers have no recoverable decision latency or threshold snapshot. Direct API transfers are outside simulation metrics.

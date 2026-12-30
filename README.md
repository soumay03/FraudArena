# Fraud Arena

Fraud Arena is a full-stack simulator for payment fraud detection. It follows a transfer from the first risk check through manual review and settlement, using fictional accounts and balances.

You can change the detection rules or the mix of legitimate and fraudulent activity, then compare how much fraud each run stops, how much gets through, and how many legitimate payments are stopped.

**Stack** · Java 21 · Spring Boot · PostgreSQL · Flyway · React · TypeScript

## What you can do

| Screen | What you can do there |
| --- | --- |
| Live Fraud Arena | Run a simulation live or one step at a time. Track decisions, precision, recall, and simulated fraud losses. |
| Review centre | Search all transfer attempts and inspect the risk score, triggered rules, and settlement status. |
| Fraud investigation | Investigate challenged transfers, record verification, and approve verified transfers or reject them. Review actions are recorded in an audit trail. |
| Bot management & Detection engine | Choose bot profiles and tune rule weights and decision thresholds for a session. |
| Simulation Center | Create, reopen, and compare saved sessions, or export their transfers as CSV. |

## Quick start

You'll need **JDK 21**, **Node.js 22 or newer with npm**, and a **PostgreSQL database**. Run these commands from the repository root.

1. For a fresh setup, create a local `.env` from [`.env.example`](.env.example).

   ```powershell
   Copy-Item .env.example .env
   ```

2. Set `FRAUD_ARENA_DB_URL`, `FRAUD_ARENA_DB_USERNAME`, and `FRAUD_ARENA_DB_PASSWORD` in `.env`. For local PostgreSQL, create a database and use a URL such as `jdbc:postgresql://127.0.0.1:5432/fraud_arena_dev`. For Supabase, use the **Session pooler** connection details. Flyway creates the schema on startup when the database user has the required permissions.
3. Install the frontend dependencies, build the dashboard, and start Spring Boot.

   ```powershell
   npm.cmd --prefix frontend ci
   npm.cmd --prefix frontend run build
   node scripts/start-local.mjs
   ```

   On macOS or Linux, copy the configuration with `cp .env.example .env`, run the two frontend commands with `npm`, and start the backend with `sh ./mvnw spring-boot:run`.

4. Open the [dashboard](http://127.0.0.1:8080/). In **Simulation Center**, create a **Normal** session, then click **Start simulation** in **Live Fraud Arena**. With default settings, the run generates **100 transfer attempts in 20 simulation steps**. Open **Review centre** to see the decisions or **Fraud investigation** to resolve a challenge.

## Deploy on Render

The Docker image serves the React dashboard and Spring Boot API from one HTTPS address. Render runs the app and Supabase stores the simulations.

1. In [Supabase](https://supabase.com/dashboard), open your project. Use **Connect → Session pooler** for the database host and username. In **Database Settings → SSL Configuration**, download the database CA certificate. [Supabase connection guide](https://supabase.com/docs/guides/database/psql)
2. In the [Render Dashboard](https://dashboard.render.com/), select **New → Blueprint** and connect `soumay03/FraudArena`. Select the `feature/deployment` branch and use the `render.yaml` Blueprint. Enter these values when prompted. [Render Blueprint guide](https://render.com/docs/infrastructure-as-code)

   | Setting | Value |
   | --- | --- |
   | `FRAUD_ARENA_DB_URL` | `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=verify-full&sslrootcert=/etc/secrets/supabase-ca.crt` |
   | `FRAUD_ARENA_DB_USERNAME` | The username shown under Session pooler, including the project reference |
   | `FRAUD_ARENA_DB_PASSWORD` | Your Supabase database password |
   | `FRAUD_ARENA_ADMIN_PASSWORD` | A new password from your password manager, between 12 and 72 UTF-8 bytes |

3. Open the new service in Render and go to **Environment → Secret Files → Add file**. Name it `supabase-ca.crt`, paste the certificate contents, then select **Save and deploy**. The app needs the certificate before it can connect to Supabase. If its first build is still in progress, use **Save, rebuild, and deploy**. [Render secret files](https://render.com/docs/configure-environment-variables#secret-files)
4. Once Render shows **Live**, open the service's `onrender.com` URL. Sign in as `admin` with the password you set in Render. Create a **Normal** simulation, run it, then reload the dashboard to verify that the session is still there.

The free web service sleeps after 15 minutes without traffic. Allow about a minute for the first visit after it sleeps. [Render free tier](https://render.com/docs/free)

## How it works

The React dashboard calls a Spring Boot API that runs simulations, processes transfers, and serves reports. PostgreSQL stores the session settings, account balances, transfer decisions, and review history. [Frontend source](frontend/src)

- **Generate transfers.** Each session creates its own fictional accounts and bots. At each simulation step, enabled bots make transfers that represent activity such as regular shopping, business payments, or attempted fraud. Bots and direct API requests use the same transfer service. [Transfer service](src/main/java/com/fraudarena/transaction/TransferService.java)
- **Score the risk.** The engine adds points for rules triggered by signals such as a large amount, several recent attempts, or an unfamiliar device. It applies the session's thresholds and records the score and the rules that contributed to it. **ALLOW** proceeds to balance checks, **CHALLENGE** waits for review, and **BLOCK** stops the transfer.
- **Review and settle.** A challenge keeps balances untouched while it is pending. After verification passes, a reviewer can approve it, and the backend checks funds again before moving them. The ledger keeps the original fraud decision alongside the final outcome. Retrying the same request with the same idempotency key cannot settle it twice.
- **Measure the outcome.** The simulator records whether each attempt represents fraud or legitimate activity after the engine makes its decision. The report uses those labels to measure fraud caught, simulated losses, and false positives. Pending challenges are excluded from final detection metrics until they are resolved. [Reporting service](src/main/java/com/fraudarena/simulation/SimulationReportService.java)

For example, a legitimate business payment can trigger the amount rule and be challenged. If a reviewer verifies and approves it and settlement succeeds, the transfer still appears as **CHALLENGE** in the decision history and **COMPLETED** in the ledger. If the reviewer rejects it, the report counts it as a false positive.

## Development and tests

- [Swagger UI](http://127.0.0.1:8080/swagger-ui.html) documents the API while the app is running.
- Run `.\mvnw.cmd '-Dmaven.repo.local=.maven-cache' test` on Windows or `sh ./mvnw test` on macOS or Linux for backend tests with H2.
- See the [frontend guide](frontend/README.md) for Vite and Playwright, and the [PostgreSQL test script](scripts/test-postgres.ps1) for Docker-based integration tests.

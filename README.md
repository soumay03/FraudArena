# Fraud Arena

Fraud Arena is a simulated payment system for measuring how well fraud rules flag suspicious transactions while letting honest payments through. The initial backend provides database configuration and a health endpoint.

## Build and test

Install JDK 21 and point `JAVA_HOME` to it. The Maven Wrapper supplies Maven. From the project root in PowerShell, run the following commands.

```powershell
.\mvnw.cmd --version
.\mvnw.cmd clean verify
```

The tests start the application with an in-memory H2 database and call `/api/health`, so the build can run without Supabase credentials. The packaged application uses PostgreSQL.

On macOS or Linux, use `./mvnw` in place of `mvnw.cmd`.

If Maven cannot write to its default cache, run `.\mvnw.cmd '-Dmaven.repo.local=.maven-cache' clean verify`. The same option works with `spring-boot:run`.

## Connect to Supabase and run

1. Create or open your Supabase project. In the dashboard, open **Connect** and choose **Session pooler** on port `5432`. This connection works on IPv4-only networks. [Supabase connection guide](https://supabase.com/docs/guides/database/connecting-to-postgres)
2. Copy `.env.example` to `.env` in the project root (`Copy-Item .env.example .env` in PowerShell or `cp .env.example .env` in a Unix shell). Fill in the three values below. Git ignores `.env`, and `.env.example` contains only placeholders.

   | Variable | Value |
   | --- | --- |
   | `FRAUD_ARENA_DB_URL` | `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require` with the exact host from **Connect** |
   | `FRAUD_ARENA_DB_USERNAME` | The username shown in **Connect**, typically `postgres.<project-ref>` |
   | `FRAUD_ARENA_DB_PASSWORD` | Your Supabase project's database password |

   Spring Boot reads `.env` as a Java properties file. Write unquoted `KEY=value` lines and use `\\` for a literal backslash. You can also set the same variables in your shell or IDE. Environment variables take precedence over `.env`.

3. Start the app from the project root. The app uses the `postgres` profile by default.

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

4. Open `http://localhost:8080/api/health`. It returns HTTP `200` and `{"status":"UP"}` when the app is serving requests. Open `http://localhost:8080/actuator/health` to check overall health, including the database connection.

Hibernate's automatic schema management is disabled. This setup requires no tables.

## Backend structure

Fraud Arena is a modular monolith. One Spring Boot application contains feature packages under `src/main/java/com/fraudarena`. As each feature grows, keep its controllers, business logic, and persistence code together in its package.

| Package | Responsibility |
| --- | --- |
| `health` | Application health endpoint |
| `transaction` | Planned transaction intake and payment storage |
| `fraud` | Planned fraud rules, risk scoring, and decisions |
| `simulation` | Planned simulated payments and their ground-truth labels |
| `scoreboard` | Planned metrics that compare decisions with simulation labels |

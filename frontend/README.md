# Fraud Arena dashboard

The React/TypeScript dashboard opens directly on the local Spring Boot server. The backend owns simulation state, settings, balances, decisions, review history and performance reports. An empty database opens with a session creation form.

## Development

Start the backend from the repository root with its PostgreSQL or Supabase configuration. Run these commands from the frontend directory.

```powershell
npm.cmd ci
npm.cmd run dev
```

Open the development dashboard to go straight to Live Fraud Arena. Vite forwards `/api` to the backend. Override its default address with the `FRAUD_ARENA_API_PROXY` environment variable if needed. [Dashboard](http://127.0.0.1:5173/)

## Production build and browser tests

`npm.cmd run build` type-checks the client and produces `dist/`. Building the Maven package afterward includes those assets in the Spring Boot JAR.

`npm.cmd run test:e2e` runs Playwright against a real backend and creates a test simulation. Point `ARENA_E2E_URL` at a disposable local instance. [Full setup, evaluation definitions, API examples, and test instructions](../README.md)

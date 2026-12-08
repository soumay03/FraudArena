# Fraud Arena frontend

Run the dashboard from this directory.

```powershell
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5173. Run `npm.cmd run build` to create a production build in `dist/`.

The demo opens as Alex Morgan, a fraud analyst and simulation administrator. In **Live fraud arena**, pause or resume the feed, change its interval, generate a transfer, or end the session to archive it. **Review centre** records simulated verification and review decisions. **Bot management** and **Detection engine** change how future transfers are generated and scored. **Simulation history** contains completed sessions, performance charts, and downloadable CSV reports.

The browser generates the transfer stream and saves the workspace in local storage. The demo role, transactions, verification, and reports use synthetic data. No credentials or server setup are required.

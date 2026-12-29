# SwiftTill licence server

A small Cloudflare Worker with a D1 database. It holds shop accounts, subscriptions, activated phones and payment notes. It never receives products, bills or backups.

- `/admin`: your private admin page
- `/api/v1/activate` and `/api/v1/refresh`: used by the app

Setup and daily use are explained in [docs/LICENSING_AND_BACKUPS.md](../docs/LICENSING_AND_BACKUPS.md).

To try it on your own computer (needs Node.js 22 or newer):

```bash
npm install && npm run setup-keys && npm run db:local && npm run dev
```

Then open http://localhost:8787/admin. Run the tests with `npm test`.

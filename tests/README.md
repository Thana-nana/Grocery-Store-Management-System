# Browser tests

With Node.js installed, run these commands from the repository root:

```powershell
npm install --no-save --no-package-lock playwright
npx playwright install chromium
node tests/delivery-details.cjs
```

This check supplies sample delivery orders directly to the browser. It checks that the first order opens automatically and that choosing another row changes the details. It does not require a server or a MySQL login.

# Licences and backups

## How it works

| Part | Where it lives |
| --- | --- |
| Products, stock and bills | SQLite on the shop's phone |
| Shop accounts, licences, payments | Your licence server (Cloudflare) |
| Weekly backups | The shop owner's own Google Drive, encrypted |

- Each shop gets a Shop ID and an activation code from you. By default the code works on one phone, so a copied app cannot be used without a new code from you.
- The app checks the licence about once a day when online. It keeps working for 14 days without internet.
- When a licence ends or you deactivate it, the shop cannot make new bills. It can still see and export old records and make backups.
- No app can be made completely copy-proof. Someone with the source code could remove the checks, so keep this repository private.

## First-time setup

You need a free Cloudflare account, a Google account and Node.js 22 or newer.

### 1. Licence server

In the `license-server` folder:

```bash
npm install
```

```bash
npx wrangler login
```

```bash
npx wrangler d1 create swifttill-licenses
```

Copy the printed `database_id` into `wrangler.jsonc`. Keep the binding name `DB`. Then:

```bash
npm run setup-keys
```

```bash
npm run db:remote
```

```bash
npm run deploy
```

```bash
npx wrangler secret bulk secrets.local.json
```

`deploy` prints your server address, for example `https://swifttill-licenses.yourname.workers.dev`.

**Keep a private copy of `secrets.local.json`.** `ADMIN_KEY` in it is your admin sign-in key. If you lose `LICENSE_PRIVATE_KEY`, you must send every shop a new version of the app. Never commit or share this file.

### 2. App settings

Create `.env` in the main project folder with your server address and the public key that `setup-keys` printed:

```
LICENSE_SERVER_URL=https://swifttill-licenses.yourname.workers.dev
LICENSE_PUBLIC_KEY=...
```

A release build stops with an error if these are missing. A debug build without them only shows a "built without licence settings" message.

### 3. Google Drive

In [Google Cloud Console](https://console.cloud.google.com):

1. Create a project and enable the **Google Drive API**.
2. Set up the OAuth consent screen for **External** users and add only the scope `.../auth/drive.file`. It lets the app see only files it created.
3. Publish the app to **production**. In testing mode, access stops after 7 days and weekly backups fail.
4. Create an OAuth client of type **Android** with package name `com.aistudio.swifttill.rmposk` and the SHA-1 of the key that signs your app. Create one client for each signing key you use. If you sell through Google Play, also add the Play app signing SHA-1.

To see a key's SHA-1:

```bash
keytool -list -v -keystore my-upload-key.jks -alias upload
```

### 4. Test on a real phone before selling

Activate, make a bill, back up, view the backup, restore it, undo the restore, then deactivate the shop in the admin page and press **Check licence** in the app.

## Daily use (you)

Open `<your server address>/admin` and sign in with `ADMIN_KEY`.

- **New shop**: enter its name and the Gmail address for backups. Send the owner the Shop ID and activation code. The code is shown only once.
- **Payment received**: renew the shop. Its end date moves forward and the payment is recorded.
- **Stop or restart a shop**: deactivate or activate it. The phone follows at its next check, or after at most 14 days if it stays offline.
- **New or lost phone**: remove the old phone. You get a new code for the new one.
- **Last backup**: shows which shops' backups are not working.

## Daily use (shop owner)

1. Enter the Shop ID and activation code.
2. Open **Settings > Backups**, set a backup password and press **Back up now**. Choose the registered Gmail account when Google asks.
3. After that, backups run by themselves at the end of each week (Sunday from 8 pm). If the phone is off or offline, the backup runs later.

The owner can view the bills in an old backup without changing current records, restore a backup, undo the last restore, delete backups, and save or open a backup file.

**New phone**: add the registered Gmail account to it, activate with a new code, then restore the latest backup using the backup password.

## Good to know

- **Nobody can recover a forgotten backup password**, including you.
- Backups contain products, stock and bills. They do not contain the login, printer or business profile settings.
- A backup opens only in an app activated for the same shop, and only with its password.
- Old backups are never deleted automatically. They use the owner's own Drive space.
- Android can delay background work, and some phone brands stop it completely. The app shows a notice when a backup fails, and the admin page shows each shop's last backup.
- Phones without Google Play services cannot back up to Drive, but can save backup files.

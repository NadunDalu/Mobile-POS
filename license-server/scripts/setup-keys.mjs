// Creates the server's secrets once. Run: npm run setup-keys
import { existsSync, writeFileSync } from 'node:fs';
import { generateKeyPairSync, randomBytes } from 'node:crypto';

const file = new URL('../secrets.local.json', import.meta.url);
if (existsSync(file)) {
  console.error('secrets.local.json already exists. Replacing the keys would lock out every shop, so nothing was changed.');
  process.exit(1);
}

const { privateKey, publicKey } = generateKeyPairSync('ec', { namedCurve: 'P-256' });
const secrets = {
  ADMIN_KEY: randomBytes(30).toString('base64url'),
  LICENSE_PRIVATE_KEY: privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64'),
};
const options = { mode: 0o600 };
writeFileSync(file, JSON.stringify(secrets, null, 2), options);
writeFileSync(
  new URL('../.dev.vars', import.meta.url),
  Object.entries(secrets).map(([k, v]) => `${k}="${v}"\n`).join(''),
  options,
);

console.log(`Saved to license-server/secrets.local.json. Keep a private copy somewhere safe and never share or commit it.

Admin sign-in key: the ADMIN_KEY value in that file.

Add this line to the .env file in the main project folder, then build the app:
LICENSE_PUBLIC_KEY=${publicKey.export({ type: 'spki', format: 'der' }).toString('base64')}`);

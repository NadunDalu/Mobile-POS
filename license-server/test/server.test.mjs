import assert from 'node:assert/strict';
import { createHash, generateKeyPairSync, sign, verify } from 'node:crypto';
import { after, before, test } from 'node:test';
import { createTestHarness } from 'wrangler';
import { addMonths } from '../src/admin-api.js';

const DAY = 86_400_000;
const ORIGIN = 'https://licences.test';
const ADMIN_KEY = 'test-admin-key-that-is-long-enough-000';
const server = generateKeyPairSync('ec', { namedCurve: 'P-256' });
const root = new URL('../', import.meta.url);
let harness, db, cookie, ip = 0;

before(async () => {
  harness = createTestHarness({
    workers: [{
      configPath: new URL('wrangler.jsonc', root),
      secrets: { ADMIN_KEY, LICENSE_PRIVATE_KEY: server.privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64') },
    }],
  });
  await harness.listen();
  const worker = harness.getWorker();
  await worker.applyD1Migrations('DB');
  db = (await worker.getEnv()).DB;
  const response = await call('/admin/api/login', { method: 'POST', body: { key: ADMIN_KEY } });
  assert.equal(response.status, 200);
  cookie = response.headers.get('set-cookie').split(';')[0];
});
after(() => harness.close());

const call = (path, { method = 'GET', body, headers = {} } = {}) =>
  harness.fetch(ORIGIN + path, {
    method,
    redirect: 'manual',
    headers: { origin: ORIGIN, 'cf-connecting-ip': '10.0.0.1', ...(body ? { 'content-type': 'application/json' } : {}), ...headers },
    body: body ? (typeof body === 'string' ? body : JSON.stringify(body)) : undefined,
  });
const admin = async (path, method, body) => {
  const response = await call('/admin/api' + path, { method, body, headers: { cookie } });
  return { status: response.status, data: await response.json() };
};
const shopInput = { name: 'City Mart', ownerName: 'N', phone: '1', backupEmail: 'City@gmail.com', notes: '', plan: 'monthly', maxDevices: 1, initialDays: 30 };
const newShop = async (extra = {}) => (await admin('/shops', 'POST', { ...shopInput, ...extra })).data;

function phone() {
  const keys = generateKeyPairSync('ec', { namedCurve: 'P-256' });
  const spki = keys.publicKey.export({ type: 'spki', format: 'der' });
  const deviceId = createHash('sha256').update(spki).digest('hex');
  const send = async (path, payload, signer = keys.privateKey) => {
    const body = JSON.stringify(payload);
    const response = await call(path, {
      method: 'POST', body,
      headers: { 'cf-connecting-ip': `10.1.0.${++ip}`, 'x-device-signature': sign('sha256', Buffer.from(body), { key: signer, dsaEncoding: 'ieee-p1363' }).toString('base64') },
    });
    return { status: response.status, data: await response.json() };
  };
  return {
    keys, deviceId,
    activate: (shopId, code, signer) => send('/api/v1/activate', { action: 'activate', shopId, code, publicKey: spki.toString('base64'), deviceName: 'Test phone', appVersion: '1.0' }, signer),
    refresh: (shopId, extra = {}, signer) => send('/api/v1/refresh', { action: 'refresh', shopId, deviceId, appVersion: '1.1', ...extra }, signer),
  };
}
function readToken(token) {
  const [body, signature] = token.split('.');
  assert.ok(verify('sha256', Buffer.from(body), { key: server.publicKey, dsaEncoding: 'ieee-p1363' }, Buffer.from(signature, 'base64url')));
  return JSON.parse(Buffer.from(body, 'base64url'));
}

test('admin API needs a valid session and the same origin', async () => {
  assert.equal((await call('/admin/api/shops')).status, 401);
  assert.equal((await call('/admin/api/shops', { headers: { cookie: `swifttill_admin=${Date.now() + DAY}.${'0'.repeat(64)}` } })).status, 401);
  const foreign = await call('/admin/api/shops', { method: 'POST', body: shopInput, headers: { cookie, origin: 'https://evil.test' } });
  assert.equal(foreign.status, 403);
});

test('repeated wrong admin keys are blocked', async () => {
  const attempt = (key) => call('/admin/api/login', { method: 'POST', body: { key }, headers: { 'cf-connecting-ip': '10.9.9.9' } });
  for (let i = 0; i < 10; i++) assert.equal((await attempt('wrong')).status, 401);
  assert.equal((await attempt(ADMIN_KEY)).status, 429);
});

test('activation returns a signed licence and the code is never stored or listed', async () => {
  const shop = await newShop();
  const p = phone();
  const result = await p.activate(shop.id.toLowerCase(), shop.activationCode.toLowerCase().replaceAll('-', ' '));
  assert.equal(result.status, 200);
  const licence = readToken(result.data.token);
  assert.equal(licence.shopId, shop.id);
  assert.equal(licence.deviceId, p.deviceId);
  assert.equal(licence.backupEmail, 'city@gmail.com');
  assert.equal(licence.offlineUntil - licence.issuedAt, 14 * DAY);
  const { data } = await admin(`/shops/${shop.id}`, 'GET');
  assert.equal('code_hash' in data.shop, false);
  assert.equal(JSON.stringify(data).includes(shop.activationCode.replaceAll('-', '')), false);
});

test('a shared code cannot activate a second phone, even at the same moment', async () => {
  const shop = await newShop();
  const results = await Promise.all([1, 2, 3, 4].map(() => phone().activate(shop.id, shop.activationCode)));
  assert.deepEqual(results.map((r) => r.status).sort(), [200, 409, 409, 409]);
});

test('the same phone may activate again', async () => {
  const shop = await newShop();
  const p = phone();
  assert.equal((await p.activate(shop.id, shop.activationCode)).status, 200);
  assert.equal((await p.activate(shop.id, shop.activationCode)).status, 200);
});

test('wrong codes and unknown shops get the same answer', async () => {
  const shop = await newShop();
  const wrong = await phone().activate(shop.id, 'AAAAA-AAAAA-AAAAA-AAAAA');
  const unknown = await phone().activate('SHOP-00000000', shop.activationCode);
  assert.equal(wrong.status, 403);
  assert.deepEqual(wrong.data, unknown.data);
});

test('requests signed by another phone are refused', async () => {
  const shop = await newShop();
  const p = phone();
  assert.equal((await p.activate(shop.id, shop.activationCode, phone().keys.privateKey)).status, 401);
  await p.activate(shop.id, shop.activationCode);
  assert.equal((await p.refresh(shop.id, {}, phone().keys.privateKey)).status, 401);
});

test('deactivating reaches the phone at its next refresh', async () => {
  const shop = await newShop();
  const p = phone();
  await p.activate(shop.id, shop.activationCode);
  await admin(`/shops/${shop.id}/status`, 'POST', { status: 'suspended' });
  assert.equal(readToken((await p.refresh(shop.id)).data.token).status, 'suspended');
  assert.equal((await phone().activate(shop.id, shop.activationCode)).data.error, 'suspended');
  await admin(`/shops/${shop.id}/status`, 'POST', { status: 'active' });
  assert.equal(readToken((await p.refresh(shop.id)).data.token).status, 'active');
});

test('removing a phone frees its place and replaces the code', async () => {
  const shop = await newShop();
  const old = phone();
  await old.activate(shop.id, shop.activationCode);
  const { data: released } = await admin(`/shops/${shop.id}/devices/${old.deviceId}`, 'DELETE');
  assert.equal((await old.refresh(shop.id)).data.error, 'device_removed');
  assert.equal((await old.activate(shop.id, shop.activationCode)).status, 403);
  assert.equal((await phone().activate(shop.id, released.activationCode)).status, 200);
});

test('renewing adds to time already paid for and records the payment', async () => {
  const shop = await newShop();
  const before = (await admin(`/shops/${shop.id}`, 'GET')).data.shop.expires_at;
  const { data } = await admin(`/shops/${shop.id}/renew`, 'POST', { months: 12, amount: 15000, note: 'Cash' });
  assert.equal(data.shop.expires_at, addMonths(before, 12));
  assert.equal(data.payments[0].amount, 15000);

  await db.prepare('UPDATE shops SET expires_at = ? WHERE id = ?').bind(Date.now() - 90 * DAY, shop.id).run();
  const late = (await admin(`/shops/${shop.id}/renew`, 'POST', { months: 1, amount: 0 })).data.shop.expires_at;
  assert.ok(late > Date.now() + 27 * DAY, 'late renewals start today');
});

test('months are added without skipping past short months', () => {
  assert.equal(new Date(addMonths(Date.UTC(2027, 0, 31), 1)).toISOString().slice(0, 10), '2027-02-28');
  assert.equal(new Date(addMonths(Date.UTC(2028, 1, 29), 12)).toISOString().slice(0, 10), '2029-02-28');
});

test('backup time is reported to the admin list', async () => {
  const shop = await newShop();
  const p = phone();
  await p.activate(shop.id, shop.activationCode);
  const at = Date.now() - 1000;
  await p.refresh(shop.id, { lastBackupAt: at });
  await p.refresh(shop.id);
  const row = (await admin('/shops', 'GET')).data.shops.find((s) => s.id === shop.id);
  assert.equal(row.last_backup_at, at);
  assert.equal(row.device_count, 1);
});

test('bad input is refused', async () => {
  for (const bad of [{ name: ' ' }, { backupEmail: 'nope' }, { plan: 'free' }, { maxDevices: 0 }, { initialDays: 1.5 }]) {
    assert.equal((await admin('/shops', 'POST', { ...shopInput, ...bad })).status, 400, JSON.stringify(bad));
  }
  assert.equal((await admin('/shops/SHOP-00000000', 'GET')).status, 404);
});

test('admin page has a strict content policy', async () => {
  const response = await call('/admin');
  const nonce = /nonce-(\w+)/.exec(response.headers.get('content-security-policy'))[1];
  const html = await response.text();
  assert.ok(html.includes(`<script nonce="${nonce}">`));
  assert.equal(html.includes('__NONCE__'), false);
});

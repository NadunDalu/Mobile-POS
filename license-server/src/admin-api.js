import { hmacHex, randomCode, sameSecret, sha256Hex } from './crypto.js';
import { HttpError, checkFailures, int, json, logEvent, readBody, recordFailure, str } from './http.js';

const SESSION_MS = 12 * 60 * 60 * 1000;
const PLANS = ['trial', 'monthly', 'yearly', 'custom'];

const cookie = (value, maxAge) =>
  `swifttill_admin=${value}; Path=/admin; HttpOnly; Secure; SameSite=Strict; Max-Age=${maxAge}`;

async function hasSession(request, env, now) {
  const match = /(?:^|;\s*)swifttill_admin=(\d+)\.([0-9a-f]{64})/.exec(request.headers.get('cookie') ?? '');
  if (!match || Number(match[1]) < now) return false;
  return sameSecret(match[2], await hmacHex(env.ADMIN_KEY, `session:${match[1]}`));
}

async function login(request, env, now) {
  const { data } = await readBody(request);
  const failureKey = `login:${request.headers.get('cf-connecting-ip') ?? 'unknown'}`;
  await checkFailures(env, failureKey, now);
  if (!(await sameSecret(str(data.key, 'Admin key', { max: 200 }), env.ADMIN_KEY))) {
    await recordFailure(env, failureKey, now);
    throw new HttpError(401, 'wrong_key', 'That admin key is not correct.');
  }
  const expires = now + SESSION_MS;
  const value = `${expires}.${await hmacHex(env.ADMIN_KEY, `session:${expires}`)}`;
  return json({ ok: true }, 200, { 'set-cookie': cookie(value, SESSION_MS / 1000) });
}

export function addMonths(timestamp, months) {
  const date = new Date(timestamp);
  const day = date.getUTCDate();
  date.setUTCDate(1);
  date.setUTCMonth(date.getUTCMonth() + months);
  const lastDay = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1, 0)).getUTCDate();
  date.setUTCDate(Math.min(day, lastDay));
  return date.getTime();
}

async function newActivationCode() {
  const raw = randomCode(20);
  return { code: raw.match(/.{5}/g).join('-'), hash: await sha256Hex(raw) };
}

function shopFields(data) {
  const email = str(data.backupEmail, 'Gmail address', { required: true, max: 254 }).toLowerCase();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new HttpError(400, 'invalid', 'Enter a valid Gmail address.');
  if (!PLANS.includes(data.plan)) throw new HttpError(400, 'invalid', 'Choose a plan.');
  return {
    name: str(data.name, 'Shop name', { required: true, max: 100 }),
    ownerName: str(data.ownerName, 'Owner name', { max: 100 }),
    phone: str(data.phone, 'Phone', { max: 40 }),
    email,
    notes: str(data.notes, 'Notes', { max: 1000 }),
    plan: data.plan,
    maxDevices: int(data.maxDevices, 'Phone limit', 1, 50),
  };
}

const publicShop = ({ code_hash, ...shop }) => shop;

async function requireShop(env, id) {
  const shop = await env.DB.prepare('SELECT * FROM shops WHERE id = ?').bind(id).first();
  if (!shop) throw new HttpError(404, 'not_found', 'Shop not found.');
  return shop;
}

async function listShops(env) {
  const { results } = await env.DB.prepare(
    `SELECT s.*, COUNT(d.id) AS device_count, MAX(d.last_seen_at) AS last_seen_at, MAX(d.last_backup_at) AS last_backup_at
     FROM shops s LEFT JOIN devices d ON d.shop_id = s.id GROUP BY s.id ORDER BY s.name COLLATE NOCASE`,
  ).all();
  return json({ shops: results.map(publicShop) });
}

async function shopDetail(env, id) {
  const shop = await requireShop(env, id);
  const [devices, payments, events] = await env.DB.batch([
    env.DB.prepare(
      'SELECT id, name, app_version, activated_at, last_seen_at, last_backup_at FROM devices WHERE shop_id = ? ORDER BY activated_at',
    ).bind(id),
    env.DB.prepare('SELECT * FROM payments WHERE shop_id = ? ORDER BY at DESC, id DESC LIMIT 50').bind(id),
    env.DB.prepare('SELECT * FROM events WHERE shop_id = ? ORDER BY at DESC, id DESC LIMIT 50').bind(id),
  ]);
  return json({ shop: publicShop(shop), devices: devices.results, payments: payments.results, events: events.results });
}

async function createShop(request, env, now) {
  const { data } = await readBody(request);
  const f = shopFields(data);
  const days = int(data.initialDays, 'First period (days)', 1, 3660);
  const id = `SHOP-${randomCode(8)}`;
  const { code, hash } = await newActivationCode();
  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO shops (id, name, owner_name, phone, backup_email, notes, plan, max_devices, expires_at, code_hash, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    ).bind(id, f.name, f.ownerName, f.phone, f.email, f.notes, f.plan, f.maxDevices, now + days * 86_400_000, hash, now, now),
    logEvent(env, id, now, 'shop_created', `${f.plan}, ${days} days`),
  ]);
  return json({ id, activationCode: code }, 201);
}

async function updateShop(request, env, id, now) {
  const { data } = await readBody(request);
  await requireShop(env, id);
  const f = shopFields(data);
  await env.DB.batch([
    env.DB.prepare(
      `UPDATE shops SET name = ?, owner_name = ?, phone = ?, backup_email = ?, notes = ?, plan = ?, max_devices = ?, updated_at = ?
       WHERE id = ?`,
    ).bind(f.name, f.ownerName, f.phone, f.email, f.notes, f.plan, f.maxDevices, now, id),
    logEvent(env, id, now, 'details_updated'),
  ]);
  return shopDetail(env, id);
}

async function setStatus(request, env, id, now) {
  const { data } = await readBody(request);
  await requireShop(env, id);
  if (!['active', 'suspended'].includes(data.status)) throw new HttpError(400, 'invalid', 'Unknown status.');
  await env.DB.batch([
    env.DB.prepare('UPDATE shops SET status = ?, updated_at = ? WHERE id = ?').bind(data.status, now, id),
    logEvent(env, id, now, data.status === 'active' ? 'licence_activated' : 'licence_deactivated'),
  ]);
  return shopDetail(env, id);
}

async function renew(request, env, id, now) {
  const { data } = await readBody(request);
  const shop = await requireShop(env, id);
  const months = int(data.months, 'Months', 1, 60);
  const amount = Number(data.amount ?? 0);
  if (!Number.isFinite(amount) || amount < 0) throw new HttpError(400, 'invalid', 'Enter a valid amount.');
  const note = str(data.note, 'Note', { max: 200 });
  // Early renewals keep the days already paid for
  const expiresAt = addMonths(Math.max(now, shop.expires_at), months);
  await env.DB.batch([
    env.DB.prepare('UPDATE shops SET expires_at = ?, updated_at = ? WHERE id = ?').bind(expiresAt, now, id),
    env.DB.prepare('INSERT INTO payments (shop_id, at, months, amount, note, expires_at) VALUES (?, ?, ?, ?, ?, ?)')
      .bind(id, now, months, amount, note, expiresAt),
    logEvent(env, id, now, 'subscription_renewed', `${months} month(s)`),
  ]);
  return shopDetail(env, id);
}

/** Corrects a mistaken renewal. */
async function setExpiry(request, env, id, now) {
  const { data } = await readBody(request);
  await requireShop(env, id);
  const expiresAt = int(data.expiresAt, 'Expiry date', 1, 32_503_680_000_000);
  await env.DB.batch([
    env.DB.prepare('UPDATE shops SET expires_at = ?, updated_at = ? WHERE id = ?').bind(expiresAt, now, id),
    logEvent(env, id, now, 'expiry_changed', new Date(expiresAt).toISOString().slice(0, 10)),
  ]);
  return shopDetail(env, id);
}

async function replaceCode(env, id, now) {
  await requireShop(env, id);
  const { code, hash } = await newActivationCode();
  await env.DB.batch([
    env.DB.prepare('UPDATE shops SET code_hash = ?, updated_at = ? WHERE id = ?').bind(hash, now, id),
    logEvent(env, id, now, 'activation_code_replaced'),
  ]);
  return json({ id, activationCode: code });
}

/** Removes a phone. The code is replaced too, so the old phone cannot simply activate again. */
async function releaseDevice(env, id, deviceId, now) {
  await requireShop(env, id);
  const device = await env.DB.prepare('SELECT name FROM devices WHERE shop_id = ? AND id = ?').bind(id, deviceId).first();
  if (!device) throw new HttpError(404, 'not_found', 'Phone not found.');
  const { code, hash } = await newActivationCode();
  await env.DB.batch([
    env.DB.prepare('DELETE FROM devices WHERE shop_id = ? AND id = ?').bind(id, deviceId),
    env.DB.prepare('UPDATE shops SET code_hash = ?, updated_at = ? WHERE id = ?').bind(hash, now, id),
    logEvent(env, id, now, 'phone_released', device.name),
  ]);
  return json({ id, activationCode: code });
}

export async function adminApi(request, env, path, now) {
  const { method } = request;
  if (method !== 'GET' && request.headers.get('origin') !== new URL(request.url).origin) {
    throw new HttpError(403, 'bad_origin', 'Request blocked.');
  }
  if (path === '/login' && method === 'POST') return login(request, env, now);
  if (!(await hasSession(request, env, now))) throw new HttpError(401, 'signed_out', 'Please sign in.');
  if (path === '/logout' && method === 'POST') return json({ ok: true }, 200, { 'set-cookie': cookie('', 0) });
  if (path === '/shops' && method === 'GET') return listShops(env);
  if (path === '/shops' && method === 'POST') return createShop(request, env, now);

  const match = /^\/shops\/(SHOP-[0-9A-Z]{8})(?:\/([a-z]+)(?:\/([0-9a-f]{64}))?)?$/.exec(path);
  if (match) {
    const [, id, action, target] = match;
    if (!action && method === 'GET') return shopDetail(env, id);
    if (!action && method === 'PUT') return updateShop(request, env, id, now);
    if (method === 'POST' && !target) {
      if (action === 'status') return setStatus(request, env, id, now);
      if (action === 'renew') return renew(request, env, id, now);
      if (action === 'expiry') return setExpiry(request, env, id, now);
      if (action === 'code') return replaceCode(env, id, now);
    }
    if (action === 'devices' && target && method === 'DELETE') return releaseDevice(env, id, target, now);
  }
  throw new HttpError(404, 'not_found', 'Not found.');
}

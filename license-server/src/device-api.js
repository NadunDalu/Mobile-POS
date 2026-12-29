import { normalizeCode, sameSecret, sha256Hex, signToken, unb64, verifyDeviceSignature } from './crypto.js';
import { HttpError, checkFailures, json, logEvent, readBody, recordFailure, str } from './http.js';

/** How long a phone may keep billing without contacting this server. */
export const OFFLINE_GRACE_MS = 14 * 24 * 60 * 60 * 1000;

const findShop = (env, id) => env.DB.prepare('SELECT * FROM shops WHERE id = ?').bind(id).first();

async function licenceResponse(env, shop, deviceId, now) {
  const token = await signToken(env.LICENSE_PRIVATE_KEY, {
    v: 1,
    shopId: shop.id,
    shopName: shop.name,
    backupEmail: shop.backup_email,
    plan: shop.plan,
    status: shop.status,
    deviceId,
    issuedAt: now,
    expiresAt: shop.expires_at,
    offlineUntil: now + OFFLINE_GRACE_MS,
  });
  return json({ token });
}

async function requireSignature(request, publicKey, text) {
  const signature = request.headers.get('x-device-signature') ?? '';
  if (!(await verifyDeviceSignature(publicKey, signature, text))) {
    throw new HttpError(401, 'bad_signature', 'This phone could not be verified.');
  }
}

export async function activate(request, env, now) {
  const { text, data } = await readBody(request);
  const shopId = str(data.shopId, 'Shop ID', { required: true, max: 40 }).toUpperCase();
  const code = normalizeCode(str(data.code, 'Activation code', { required: true, max: 60 }));
  const publicKey = str(data.publicKey, 'Device key', { required: true, max: 300 });
  const deviceName = str(data.deviceName, 'Device name', { max: 80 }) || 'Android phone';
  const appVersion = str(data.appVersion, 'App version', { max: 30 });
  if (data.action !== 'activate') throw new HttpError(400, 'bad_request', 'Wrong action.');

  const failureKey = `activate:${request.headers.get('cf-connecting-ip') ?? 'unknown'}`;
  await checkFailures(env, failureKey, now);
  const shop = await findShop(env, shopId);
  // Same answer for an unknown shop and a wrong code, so shop IDs cannot be discovered
  if (!(await sameSecret(await sha256Hex(code), shop?.code_hash ?? '')) || !shop) {
    await recordFailure(env, failureKey, now);
    throw new HttpError(403, 'invalid_code', 'The Shop ID or activation code is incorrect.');
  }
  await requireSignature(request, publicKey, text);
  if (shop.status !== 'active') {
    throw new HttpError(403, 'suspended', 'This licence is deactivated. Please contact your supplier.');
  }

  const deviceId = await sha256Hex(unb64(publicKey));
  // One statement, so two phones cannot both take the last place
  const result = await env.DB.prepare(
    `INSERT INTO devices (shop_id, id, public_key, name, app_version, activated_at, last_seen_at)
     SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?6
     WHERE EXISTS (SELECT 1 FROM devices WHERE shop_id = ?1 AND id = ?2)
        OR (SELECT COUNT(*) FROM devices WHERE shop_id = ?1) < ?7
     ON CONFLICT(shop_id, id) DO UPDATE
       SET name = excluded.name, app_version = excluded.app_version, last_seen_at = excluded.last_seen_at`,
  ).bind(shop.id, deviceId, publicKey, deviceName, appVersion, now, shop.max_devices).run();

  if (result.meta.changes === 0) {
    await logEvent(env, shop.id, now, 'activation_blocked', `${deviceName}: phone limit reached`).run();
    throw new HttpError(409, 'device_limit', 'This licence is already in use on another phone. Ask your supplier to move it.');
  }
  await logEvent(env, shop.id, now, 'phone_activated', deviceName).run();
  return licenceResponse(env, shop, deviceId, now);
}

export async function refresh(request, env, now) {
  const { text, data } = await readBody(request);
  if (data.action !== 'refresh') throw new HttpError(400, 'bad_request', 'Wrong action.');
  const shopId = str(data.shopId, 'Shop ID', { required: true, max: 40 });
  const deviceId = str(data.deviceId, 'Device ID', { required: true, max: 64 });
  const device = await env.DB.prepare('SELECT * FROM devices WHERE shop_id = ? AND id = ?').bind(shopId, deviceId).first();
  if (!device) throw new HttpError(403, 'device_removed', 'This phone is no longer approved for this licence.');
  await requireSignature(request, device.public_key, text);

  const appVersion = str(data.appVersion, 'App version', { max: 30 });
  const lastBackupAt = Number.isInteger(data.lastBackupAt) && data.lastBackupAt > 0 ? Math.min(data.lastBackupAt, now) : null;
  await env.DB.prepare(
    `UPDATE devices SET last_seen_at = ?, app_version = ?, last_backup_at = COALESCE(?, last_backup_at)
     WHERE shop_id = ? AND id = ?`,
  ).bind(now, appVersion, lastBackupAt, shopId, deviceId).run();
  return licenceResponse(env, await findShop(env, shopId), deviceId, now);
}

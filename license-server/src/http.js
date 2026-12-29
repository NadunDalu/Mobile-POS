export class HttpError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export function json(data, status = 200, headers = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      'x-content-type-options': 'nosniff',
      ...headers,
    },
  });
}

const MAX_BODY = 16 * 1024;
export async function readBody(request) {
  if (!(request.headers.get('content-type') ?? '').startsWith('application/json')) {
    throw new HttpError(415, 'bad_request', 'Expected JSON.');
  }
  if (Number(request.headers.get('content-length') ?? 0) > MAX_BODY) {
    throw new HttpError(413, 'bad_request', 'Request is too large.');
  }
  const text = await request.text();
  if (text.length > MAX_BODY) throw new HttpError(413, 'bad_request', 'Request is too large.');
  try {
    const data = JSON.parse(text);
    if (data && typeof data === 'object' && !Array.isArray(data)) return { text, data };
  } catch {
    // Reported below
  }
  throw new HttpError(400, 'bad_request', 'Invalid JSON.');
}

export function str(value, field, { max = 200, required = false } = {}) {
  const text = typeof value === 'string' ? value.trim() : '';
  if (required && !text) throw new HttpError(400, 'invalid', `${field} is required.`);
  if (text.length > max) throw new HttpError(400, 'invalid', `${field} is too long.`);
  return text;
}

export function int(value, field, min, max) {
  if (!Number.isInteger(value) || value < min || value > max) {
    throw new HttpError(400, 'invalid', `${field} must be a whole number from ${min} to ${max}.`);
  }
  return value;
}

const WINDOW_MS = 15 * 60 * 1000;
const MAX_FAILURES = 10;

/** Blocks an address after repeated wrong keys or activation codes. */
export async function checkFailures(env, key, now) {
  const row = await env.DB.prepare('SELECT * FROM auth_failures WHERE key = ?').bind(key).first();
  if (row && now - row.window_start < WINDOW_MS && row.count >= MAX_FAILURES) {
    throw new HttpError(429, 'too_many_attempts', 'Too many failed attempts. Try again in 15 minutes.');
  }
}

export async function recordFailure(env, key, now) {
  await env.DB.batch([
    env.DB.prepare('DELETE FROM auth_failures WHERE window_start < ?').bind(now - WINDOW_MS),
    env.DB.prepare(
      `INSERT INTO auth_failures (key, window_start, count) VALUES (?, ?, 1)
       ON CONFLICT(key) DO UPDATE SET count = count + 1`,
    ).bind(key, now),
  ]);
}

export const logEvent = (env, shopId, now, type, detail = '') =>
  env.DB.prepare('INSERT INTO events (shop_id, at, type, detail) VALUES (?, ?, ?, ?)').bind(shopId, now, type, detail);

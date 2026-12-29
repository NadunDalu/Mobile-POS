const enc = new TextEncoder();
const EC = { name: 'ECDSA', namedCurve: 'P-256' };
const SIGN = { name: 'ECDSA', hash: 'SHA-256' };

export const b64 = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes)));
export const unb64 = (text) => Uint8Array.from(atob(text), (c) => c.charCodeAt(0));
const b64url = (bytes) => b64(bytes).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
const hex = (bytes) => [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, '0')).join('');

export async function sha256Hex(data) {
  return hex(await crypto.subtle.digest('SHA-256', typeof data === 'string' ? enc.encode(data) : data));
}

/** Compares two secrets without revealing where they differ. */
export async function sameSecret(a, b) {
  const [x, y] = await Promise.all([sha256Hex(a), sha256Hex(b)]);
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x.charCodeAt(i) ^ y.charCodeAt(i);
  return diff === 0;
}

export async function hmacHex(key, text) {
  const k = await crypto.subtle.importKey('raw', enc.encode(key), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return hex(await crypto.subtle.sign('HMAC', k, enc.encode(text)));
}

/** No I, L, O or U, so codes can be read out over the phone. */
const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
export function randomCode(length) {
  return [...crypto.getRandomValues(new Uint8Array(length))].map((b) => ALPHABET[b % 32]).join('');
}
export function normalizeCode(code) {
  return code.toUpperCase().replace(/[^0-9A-Z]/g, '').replaceAll('O', '0').replace(/[IL]/g, '1');
}

/** Token format: base64url(JSON payload) "." base64url(ECDSA P-256 signature, r||s). */
export async function signToken(privateKeyBase64, payload) {
  const key = await crypto.subtle.importKey('pkcs8', unb64(privateKeyBase64), EC, false, ['sign']);
  const body = b64url(enc.encode(JSON.stringify(payload)));
  return `${body}.${b64url(await crypto.subtle.sign(SIGN, key, enc.encode(body)))}`;
}

export async function verifyDeviceSignature(publicKeyBase64, signatureBase64, text) {
  try {
    const key = await crypto.subtle.importKey('spki', unb64(publicKeyBase64), EC, false, ['verify']);
    return await crypto.subtle.verify(SIGN, key, unb64(signatureBase64), enc.encode(text));
  } catch {
    return false;
  }
}

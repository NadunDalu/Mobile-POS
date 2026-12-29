import adminPage from './admin.html';
import { adminApi } from './admin-api.js';
import { randomCode } from './crypto.js';
import { activate, refresh } from './device-api.js';
import { HttpError, json } from './http.js';

function renderAdmin() {
  const nonce = randomCode(24);
  return new Response(adminPage.replaceAll('__NONCE__', nonce), {
    headers: {
      'content-type': 'text/html; charset=utf-8',
      'cache-control': 'no-store',
      'content-security-policy':
        `default-src 'none'; script-src 'nonce-${nonce}'; style-src 'nonce-${nonce}'; connect-src 'self'; ` +
        "img-src data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
      'x-content-type-options': 'nosniff',
      'referrer-policy': 'no-referrer',
      'strict-transport-security': 'max-age=31536000',
    },
  });
}

export default {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    const now = Date.now();
    try {
      if ((env.ADMIN_KEY ?? '').length < 32 || !env.LICENSE_PRIVATE_KEY) {
        throw new HttpError(500, 'not_configured', 'Server secrets are not set up. See the README.');
      }
      if (pathname === '/api/v1/activate' && request.method === 'POST') return await activate(request, env, now);
      if (pathname === '/api/v1/refresh' && request.method === 'POST') return await refresh(request, env, now);
      if (pathname.startsWith('/admin/api/')) return await adminApi(request, env, pathname.slice('/admin/api'.length), now);
      if (pathname === '/admin' && request.method === 'GET') return renderAdmin();
      if (pathname === '/' && request.method === 'GET') return Response.redirect(new URL('/admin', request.url).href, 302);
      throw new HttpError(404, 'not_found', 'Not found.');
    } catch (error) {
      if (error instanceof HttpError) return json({ error: error.code, message: error.message }, error.status);
      console.error(error);
      return json({ error: 'server_error', message: 'Something went wrong. Please try again.' }, 500);
    }
  },
};

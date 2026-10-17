/**
 * The Content Security Policy (W-079, Q-18): a second layer behind output escaping, so an injected script cannot run.
 * Scripts need the per-request nonce Next puts on its own inline scripts (`strict-dynamic` then lets those load their
 * chunks); nothing else may execute. No third-party origin is allowed anywhere: the app talks to itself only — with one exception,
 * `img-src` may load map tiles from OpenStreetMap's own server (`tile.openstreetmap.org`), for the picker that places a customer on a map.
 * It is a picture host: nothing from it can run, and nothing is sent to it but the tile's own address.
 *
 * - Styles may be inline (`style-src 'self' 'unsafe-inline'`): the toast and popup libraries add `<style>` elements and
 *   `style=""` attributes at runtime, which cannot carry our nonce (the e2e suite watches for violations and showed it).
 *   Inline style cannot run script, so the policy's job — stopping injected script — is unchanged. A nonce next to
 *   'unsafe-inline' would switch the latter off, so styles do not use one.
 * - `'unsafe-eval'` only in development (React's debugging); never in production.
 * - `frame-ancestors 'none'` and `form-action 'self'`: nobody may frame the app, forms post to us only.
 */
export function buildCsp({ nonce, development }: { nonce: string; development: boolean }): string {
  const directives = [
    "default-src 'self'",
    `script-src 'self' 'nonce-${nonce}' 'strict-dynamic'${development ? " 'unsafe-eval'" : ""}`,
    "style-src 'self' 'unsafe-inline'",
    "img-src 'self' blob: data: https://tile.openstreetmap.org",
    "font-src 'self'",
    "connect-src 'self'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ];
  return directives.join("; ");
}

/** A fresh, unguessable value for each request. */
export function newNonce(): string {
  return btoa(crypto.randomUUID());
}

export const CSP_HEADER = "Content-Security-Policy";
export const CSP_REPORT_ONLY_HEADER = "Content-Security-Policy-Report-Only";

import "server-only";

/**
 * Who the caller is, as Spring needs to see it (ADR-033). Our server calls Spring from its own
 * address, so without this every user shares one sign-in rate-limit bucket (20 a minute for the
 * whole deployment — anyone could lock everyone out) and every session and audit row records the
 * web server's address. Spring trusts `X-Forwarded-For` only from a local/private peer — which our
 * server is — and our reverse proxy **overwrites** the header with the real client address
 * (`security.md` → Deployment), so a browser cannot choose its own bucket in production.
 */
export type ClientContext = { forwardedFor?: string; userAgent?: string };

export function clientContext(incoming: Headers): ClientContext {
  return {
    forwardedFor: incoming.get("x-forwarded-for") ?? undefined,
    userAgent: incoming.get("user-agent") ?? undefined,
  };
}

/** The headers to add to a call to Spring on the caller's behalf. */
export function clientHeaders(context: ClientContext | undefined): Record<string, string> {
  const headers: Record<string, string> = {};
  if (context?.forwardedFor) headers["X-Forwarded-For"] = context.forwardedFor;
  if (context?.userAgent) headers["User-Agent"] = context.userAgent;
  return headers;
}

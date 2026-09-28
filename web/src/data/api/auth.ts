/**
 * The browser's calls to our own sign-in/sign-out Route Handlers (`app/api/auth/*`). They are not
 * Spring endpoints, so they bypass the typed client — but they still live here, in the data layer,
 * so no component calls `fetch` itself (rule D1).
 */
export type SignInResult = { ok: true } | { ok: false; status: number; body: unknown };

export async function signIn(username: string, password: string): Promise<SignInResult> {
  const res = await fetch("/api/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username, password }),
  });
  if (res.ok) return { ok: true };
  return { ok: false, status: res.status, body: await res.json().catch(() => null) };
}

export async function signOut(): Promise<void> {
  await fetch("/api/auth/logout", { method: "POST" });
}

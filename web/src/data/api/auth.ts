import { ApiError } from "./errors";

/**
 * The browser's calls to our own sign-in/sign-out Route Handlers (`app/api/auth/*`). They are not
 * Spring endpoints, so they bypass the typed client — but they still live here, in the data layer,
 * so no component calls `fetch` itself (rule D1). Failures are the app's one error type.
 */
export type SignInResult = { ok: true } | { ok: false; error: ApiError };

export async function signIn(username: string, password: string): Promise<SignInResult> {
  let res: Response;
  try {
    res = await fetch("/api/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password }),
    });
  } catch (cause) {
    return { ok: false, error: ApiError.network(cause) };
  }
  if (res.ok) return { ok: true };
  return { ok: false, error: ApiError.fromResponse(res, await res.json().catch(() => null)) };
}

export async function signOut(): Promise<void> {
  await fetch("/api/auth/logout", { method: "POST" });
}

/**
 * Where to go after sign-in. Only a same-site path is allowed — `?next=https://evil.example`
 * or `//evil.example` would otherwise turn the login page into an open redirect.
 */
export function safeNext(next: string | null | undefined): string {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")) {
    return "/";
  }
  return next;
}

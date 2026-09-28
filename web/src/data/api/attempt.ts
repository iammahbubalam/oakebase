import "server-only";
import { notFound, redirect } from "next/navigation";
import { isApiError, type ErrorSnapshot } from "./errors";

export type Attempt<T> = { ok: true; data: T } | { ok: false; error: ErrorSnapshot };

/**
 * Runs a server loader and turns the backend's **expected** failures into what the page shows —
 * the way the Next docs model expected errors (as values, not thrown into a boundary, whose message
 * production builds hide):
 * - `not_found` → the not-found page ("not found, or not available to you" — rule F5);
 * - `unauthenticated` → /login;
 * - any other ApiError → `{ ok: false, error }`, which the page renders with `<ErrorState>`.
 * Anything that is not an ApiError is a bug: it is rethrown to the nearest `error.tsx`.
 *
 *   const products = await attempt(() => loadProductsPage(org.id, undefined, PAGE_SIZE));
 *   if (!products.ok) return <ErrorState error={products.error} />;
 */
export async function attempt<T>(load: () => Promise<T>): Promise<Attempt<T>> {
  try {
    return { ok: true, data: await load() };
  } catch (error) {
    if (!isApiError(error)) throw error;
    if (error.category === "not_found") notFound();
    if (error.category === "unauthenticated") redirect("/login");
    return { ok: false, error: error.toSnapshot() };
  }
}

import { defaultShouldDehydrateQuery, isServer, QueryClient } from "@tanstack/react-query";
import { isApiError } from "@/data/api/errors";

/**
 * The QueryClient settings, one place (TanStack's Next.js App Router guide, ADR-008):
 * - reads stay fresh 30 s, retry once and only for transient failures, never refetch on focus;
 * - mutations never retry — a write is retried by the user, with the same Idempotency-Key (rule E5);
 * - pending queries are dehydrated too, so a server prefetch that is still streaming hydrates.
 */
export function makeQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        retry: (count, error) => count < 1 && (!isApiError(error) || error.isTransient),
        refetchOnWindowFocus: false,
      },
      mutations: { retry: false },
      dehydrate: {
        shouldDehydrateQuery: (query) =>
          defaultShouldDehydrateQuery(query) || query.state.status === "pending",
      },
    },
  });
}

let browserClient: QueryClient | undefined;

/**
 * A new client for every server render — nothing cached is ever shared between users or requests
 * — and one for the life of the browser tab.
 */
export function getQueryClient(): QueryClient {
  if (isServer) return makeQueryClient();
  return (browserClient ??= makeQueryClient());
}

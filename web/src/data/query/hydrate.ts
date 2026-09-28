import "server-only";
import { dehydrate, type DehydratedState, type QueryClient } from "@tanstack/react-query";
import { makeQueryClient } from "./client";

/**
 * Prefetches on the server and returns the state to hand to the browser cache (ADR-008 option a):
 *
 *   const state = await prefetched((client) => client.prefetchQuery({ queryKey, queryFn: loader }));
 *   return <HydrationBoundary state={state}><ProductsTable … /></HydrationBoundary>;
 *
 * The browser then finds page 1 under the same key and makes no request for it. The queryFn here is
 * the server loader (Spring direct); the client component uses the browser function with the same
 * key. Each call gets its own client, so nothing is shared between requests.
 */
export async function prefetched(
  prefetch: (client: QueryClient) => Promise<unknown>,
): Promise<DehydratedState> {
  const client = makeQueryClient();
  await prefetch(client);
  return dehydrate(client);
}

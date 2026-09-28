import type { QueryClient } from "@tanstack/react-query";
import { makeQueryClient } from "@/data/query/client";

/**
 * The app's QueryClient with the same policies (one retry, only for transient errors), minus the
 * wall-clock wait between attempts — so tests that exercise a retry are deterministic, not a race
 * against a one-second timer on a busy machine.
 */
export function testQueryClient(): QueryClient {
  const client = makeQueryClient();
  const defaults = client.getDefaultOptions();
  client.setDefaultOptions({ ...defaults, queries: { ...defaults.queries, retryDelay: 0 } });
  return client;
}

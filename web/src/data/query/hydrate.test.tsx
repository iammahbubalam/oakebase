import { HydrationBoundary, QueryClientProvider, useQuery } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { makeQueryClient } from "./client";
import { prefetched } from "./hydrate";
import { orgKey } from "./keys";

function Products({ queryFn }: { queryFn: () => Promise<string[]> }) {
  const { data } = useQuery({ queryKey: orgKey("o1", "catalog", "products"), queryFn });
  return <p>{data ? data.join(", ") : "loading"}</p>;
}

describe("server prefetch → browser cache", () => {
  afterEach(cleanup);

  it("renders the server's data on first paint without calling the browser's query function", async () => {
    const state = await prefetched((client) =>
      client.prefetchQuery({
        queryKey: orgKey("o1", "catalog", "products"),
        queryFn: async () => ["Milk", "Ghee"],
      }),
    );
    const browserFetch = vi.fn(async () => ["from the browser"]);

    render(
      <QueryClientProvider client={makeQueryClient()}>
        <HydrationBoundary state={state}>
          <Products queryFn={browserFetch} />
        </HydrationBoundary>
      </QueryClientProvider>,
    );

    expect(screen.getByText("Milk, Ghee")).toBeTruthy();
    expect(browserFetch).not.toHaveBeenCalled();
  });

  it("does not hand another organization's data to the same component", async () => {
    const state = await prefetched((client) =>
      client.prefetchQuery({
        queryKey: orgKey("o2", "catalog", "products"),
        queryFn: async () => ["Other company"],
      }),
    );
    const browserFetch = vi.fn(async () => ["Mine"]);
    render(
      <QueryClientProvider client={makeQueryClient()}>
        <HydrationBoundary state={state}>
          <Products queryFn={browserFetch} />
        </HydrationBoundary>
      </QueryClientProvider>,
    );
    expect(screen.queryByText("Other company")).toBeNull();
    expect(await screen.findByText("Mine")).toBeTruthy();
  });
});

describe("client defaults", () => {
  it("never retries a mutation and retries a read only once, only for transient failures", async () => {
    const { ApiError } = await import("@/data/api/errors");
    const client = makeQueryClient();
    const retry = client.getDefaultOptions().queries?.retry as (n: number, e: unknown) => boolean;
    expect(client.getDefaultOptions().mutations?.retry).toBe(false);
    expect(retry(0, new ApiError(503, { code: "COMMON.CONCURRENT_CONTENTION" }))).toBe(true);
    expect(retry(1, new ApiError(503, { code: "COMMON.CONCURRENT_CONTENTION" }))).toBe(false);
    expect(retry(0, new ApiError(404, { code: "X.NOT_FOUND" }))).toBe(false);
  });
});

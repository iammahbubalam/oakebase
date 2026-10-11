import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { useCursorList, type CursorPage } from "./cursor-list";
import { orgKey } from "./keys";

/**
 * The races the data layer promises to survive (W-081, data-flow.md): a slow answer for a filter the user has already
 * left must never replace the list of the filter they are on; two organizations never share cached rows.
 */
afterEach(cleanup);

const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((r) => (resolve = r));
  return { promise, resolve };
};

describe("superseded filter responses", () => {
  it("a slow answer for the old filter never replaces the rows of the new one", async () => {
    const client = testQueryClient();
    const slowOld = deferred<CursorPage<string>>();
    const fetchFor = (filter: string) => async () =>
      filter === "old" ? slowOld.promise : { items: ["new-1", "new-2"], nextCursor: null };

    const { result, rerender } = renderHook(
      ({ filter }: { filter: string }) =>
        useCursorList(orgKey("o1", "x", "list", { filter }), fetchFor(filter), 2),
      {
        initialProps: { filter: "old" },
        wrapper: ({ children }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>,
      },
    );

    rerender({ filter: "new" }); // the user changed the filter while "old" is still in flight
    await waitFor(() => expect(result.current.rows).toEqual(["new-1", "new-2"]));

    slowOld.resolve({ items: ["old-1"], nextCursor: null }); // ...and now the old answer arrives
    await new Promise((r) => setTimeout(r, 20));
    expect(result.current.rows).toEqual(["new-1", "new-2"]);
  });
});

describe("two organizations", () => {
  it("never share a cached list, even for the same filter", async () => {
    const client = testQueryClient();
    const rowsOf = (org: string) =>
      renderHook(
        () =>
          useCursorList(
            orgKey(org, "customers", "list", {}),
            async () => ({ items: [`row of ${org}`], nextCursor: null }),
            2,
          ),
        {
          wrapper: ({ children }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>,
        },
      );
    const a = rowsOf("org-a");
    const b = rowsOf("org-b");
    await waitFor(() => expect(a.result.current.rows).toEqual(["row of org-a"]));
    await waitFor(() => expect(b.result.current.rows).toEqual(["row of org-b"]));
    expect(
      client
        .getQueryCache()
        .getAll()
        .map((q) => q.queryKey[1])
        .sort(),
    ).toEqual(["org-a", "org-b"]);
  });
});

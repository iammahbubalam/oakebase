import { HydrationBoundary, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { makeQueryClient } from "@/data/query/client";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { productsKeys } from "../keys";
import type { ProductRow } from "../mappers";
import { ProductsTable } from "./products-table.client";

const browserPage = vi.fn<(cursor: string | undefined) => Promise<CursorPage<ProductRow>>>();
vi.mock("../queries", () => ({
  fetchProductsPage: () => (cursor: string | undefined) => browserPage(cursor),
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), back: vi.fn() }) }));

const row = (code: string, status: ProductRow["status"] = "ACTIVE"): ProductRow => ({
  id: code,
  code,
  name: `Product ${code}`,
  unit: "PCS",
  category: "Grocery",
  status,
});
const lookups = { units: {}, categories: {} };

async function renderWith(firstPage: CursorPage<ProductRow>, filters = {}) {
  const state = await prefetched((client) =>
    prefetchCursorList(client, productsKeys.list("o1", filters), async () => firstPage),
  );
  render(
    <QueryClientProvider client={makeQueryClient()}>
      <HydrationBoundary state={state}>
        <ProductsTable organizationId="o1" orgSlug="demo" filters={filters} lookups={lookups} />
      </HydrationBoundary>
    </QueryClientProvider>,
  );
}

describe("ProductsTable", () => {
  afterEach(() => {
    cleanup();
    browserPage.mockReset();
  });

  it("shows the server's first page without a browser request, archived rows badged", async () => {
    await renderWith({ items: [row("MILK-1"), row("OLD-1", "ARCHIVED")], nextCursor: null });
    expect(screen.getAllByRole("row")).toHaveLength(3); // header + 2
    expect(screen.getByText("Archived")).toBeTruthy();
    expect(screen.queryByRole("button", { name: /Load more/ })).toBeNull();
    expect(browserPage).not.toHaveBeenCalled();
  });

  it("loads the next page on request and stops at the end", async () => {
    browserPage.mockResolvedValue({ items: [row("B-1")], nextCursor: null });
    await renderWith({ items: [row("A-1")], nextCursor: "opaque" });
    fireEvent.click(screen.getByRole("button", { name: "Load more products" }));
    expect(await screen.findByText("B-1")).toBeTruthy();
    expect(browserPage).toHaveBeenCalledWith("opaque");
    await waitFor(() => expect(screen.queryByRole("button", { name: /Load more/ })).toBeNull());
  });

  it("keeps the rows and offers a retry when loading more fails", async () => {
    browserPage.mockRejectedValue(new ApiError(500, { code: "COMMON.UNEXPECTED" }));
    await renderWith({ items: [row("A-1")], nextCursor: "opaque" });
    fireEvent.click(screen.getByRole("button", { name: "Load more products" }));
    expect(await screen.findByRole("button", { name: "Try again" }, { timeout: 3000 })).toBeTruthy();
    expect(screen.getByText("A-1")).toBeTruthy();
  });

  it("says when nothing matches the search", async () => {
    await renderWith({ items: [], nextCursor: null }, { q: "zzz" });
    expect(screen.getByText("No products match “zzz”.")).toBeTruthy();
  });

  it("words an empty list without assuming the user may see everything", async () => {
    await renderWith({ items: [], nextCursor: null });
    expect(screen.getByText("No products you can see yet.")).toBeTruthy();
  });
});

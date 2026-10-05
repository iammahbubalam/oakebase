import { HydrationBoundary, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { testQueryClient } from "@test/query-client";
import { suppliersKeys } from "../keys";
import type { SupplierRow } from "../mappers";
import { SuppliersTable } from "./suppliers-table.client";

const browserPage = vi.fn<(cursor: string | undefined) => Promise<CursorPage<SupplierRow>>>();
vi.mock("../queries", () => ({
  fetchSuppliersPage: () => (cursor: string | undefined) => browserPage(cursor),
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), back: vi.fn() }) }));

const row = (code: string, status: SupplierRow["status"] = "ACTIVE", preferred = false): SupplierRow => ({
  id: code,
  code,
  name: `Supplier ${code}`,
  supplierKind: "COMPANY",
  category: "Raw materials",
  paymentTermsDays: 30,
  preferred,
  status,
});

async function renderWith(firstPage: CursorPage<SupplierRow>, filters = {}) {
  const state = await prefetched((client) =>
    prefetchCursorList(client, suppliersKeys.list("o1", filters), async () => firstPage),
  );
  render(
    <QueryClientProvider client={testQueryClient()}>
      <HydrationBoundary state={state}>
        <SuppliersTable organizationId="o1" orgSlug="demo" filters={filters} />
      </HydrationBoundary>
    </QueryClientProvider>,
  );
}

describe("SuppliersTable", () => {
  afterEach(() => {
    cleanup();
    browserPage.mockReset();
  });

  it("shows the server's first page without a browser request, archived and preferred rows badged", async () => {
    await renderWith({
      items: [row("SUP-1", "ACTIVE", true), row("OLD-1", "ARCHIVED", false)],
      nextCursor: null,
    });
    expect(screen.getAllByRole("row")).toHaveLength(3); // header + 2
    expect(screen.getByText("Archived")).toBeTruthy();
    expect(screen.getAllByText("Preferred")).toHaveLength(2); // header + badge
    expect(screen.queryByRole("button", { name: /Load more/ })).toBeNull();
    expect(browserPage).not.toHaveBeenCalled();
  });

  it("loads the next page on request and stops at the end", async () => {
    browserPage.mockResolvedValue({ items: [row("B-1")], nextCursor: null });
    await renderWith({ items: [row("A-1")], nextCursor: "opaque" });
    fireEvent.click(screen.getByRole("button", { name: "Load more suppliers" }));
    expect(await screen.findByText("B-1")).toBeTruthy();
    expect(browserPage).toHaveBeenCalledWith("opaque");
    await waitFor(() => expect(screen.queryByRole("button", { name: /Load more/ })).toBeNull());
  });

  it("keeps the rows and offers a retry when loading more fails", async () => {
    browserPage.mockRejectedValue(new ApiError(500, { code: "COMMON.UNEXPECTED" }));
    await renderWith({ items: [row("A-1")], nextCursor: "opaque" });
    fireEvent.click(screen.getByRole("button", { name: "Load more suppliers" }));
    expect(await screen.findByRole("button", { name: "Try again" })).toBeTruthy();
    expect(screen.getByText("A-1")).toBeTruthy();
  });

  it("says when nothing matches the search", async () => {
    await renderWith({ items: [], nextCursor: null }, { q: "zzz" });
    expect(screen.getByText("No suppliers match this search.")).toBeTruthy();
  });

  it("words an empty list without assuming the user may see everything", async () => {
    await renderWith({ items: [], nextCursor: null });
    expect(screen.getByText("No suppliers yet. Add your first supplier to start purchasing.")).toBeTruthy();
  });
});

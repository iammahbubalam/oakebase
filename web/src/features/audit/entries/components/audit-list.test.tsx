import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AuditList } from "./audit-list.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }) }));
const GET = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});
const page = (items: object[]) => ({
  data: { items, nextCursor: null },
  response: new Response(null, { status: 200 }),
});
const entry = (over: object) => ({
  id: "a-1",
  occurredAt: "2026-10-01T10:00:00Z",
  actorId: "u-1",
  action: "CATALOG.PRODUCT_CREATED",
  entityType: "Product",
  entityId: "p-1",
  branchId: null,
  correlationId: null,
  reason: null,
  ...over,
});
const renderList = (filters = {}) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <AuditList filters={filters} timeZone="Asia/Dhaka" actorNames={{ "u-1": "Admin (admin)" }} />
    </QueryClientProvider>,
  );

describe("AuditList", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("shows who (by name), what in words and in code, and on what", async () => {
    GET.mockResolvedValue(page([entry({})]));
    renderList();
    expect(await screen.findByText("Admin (admin)")).toBeTruthy();
    expect(screen.getByText("Product created")).toBeTruthy();
    expect(screen.getByText("CATALOG.PRODUCT_CREATED")).toBeTruthy();
    expect(screen.getByText("p-1")).toBeTruthy();
  });

  it("an actor not in the user list shows the id; no actor is the system", async () => {
    GET.mockResolvedValue(page([entry({ actorId: "u-gone" }), entry({ id: "a-2", actorId: null })]));
    renderList();
    expect(await screen.findByText("u-gone")).toBeTruthy();
    expect(screen.getByText("System")).toBeTruthy();
  });

  it("passes the filters to the backend", async () => {
    GET.mockResolvedValue(page([]));
    renderList({ entityType: "Product", actorId: "u-1" });
    await waitFor(() => expect(GET).toHaveBeenCalled());
    expect(GET.mock.calls[0]![1].params.query).toMatchObject({ entityType: "Product", actorId: "u-1" });
    expect(await screen.findByText("Nothing recorded")).toBeTruthy();
  });

  it("a refusal (not a super administrator) is shown, not 'nothing recorded'", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.FORBIDDEN", message: "no", correlationId: "c" },
      response: new Response(null, { status: 403 }),
    });
    renderList();
    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(screen.queryByText("Nothing recorded")).toBeNull();
  });
});

import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { MovementsList } from "./inventory/movements/components/movements-list.client";
import { RolesTable } from "./identity/roles/components/roles-table.client";

/**
 * A list whose first page failed says so — it must never claim "nothing here" (a roles table once said
 * "No roles configured. Create your first role…" while the backend was down).
 */
vi.mock("next/navigation", () => ({
  useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }),
}));

vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  const failure = {
    error: { code: "COMMON.INTERNAL", message: "boom" },
    response: new Response(null, { status: 500 }),
  };
  return {
    api: { GET: vi.fn().mockResolvedValue(failure), POST: vi.fn(), PUT: vi.fn(), DELETE: vi.fn() },
    unwrap: dataOrThrow,
  };
});

const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);

afterEach(cleanup);

describe("a list that failed to load", () => {
  it("roles: shows the error, not the empty message", async () => {
    wrap(<RolesTable organizationId="org-1" orgSlug="acme" />);
    await waitFor(() => expect(screen.getByRole("alert")).toBeTruthy());
    expect(screen.queryByText(/No roles configured/)).toBeNull();
  });

  it("movement ledger: shows the error, not 'No movements found'", async () => {
    wrap(
      <MovementsList organizationId="org-1" orgSlug="acme" warehouseId="w-1" filters={{}} timeZone={null} />,
    );
    await waitFor(() => expect(screen.getByRole("alert")).toBeTruthy());
    expect(screen.queryByText("No movements found")).toBeNull();
  });
});

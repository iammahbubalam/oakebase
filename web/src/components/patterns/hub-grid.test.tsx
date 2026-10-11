import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { HubGrid } from "./hub-grid";

describe("HubGrid", () => {
  afterEach(cleanup);

  it("shows one link per card, inside the organization", () => {
    render(
      <HubGrid
        orgSlug="demo"
        what="inventory"
        cards={[
          { href: "/inventory/stock", title: "Stock on hand", description: "Balances." },
          { href: "/inventory/movements", title: "Movement ledger", description: "Every movement." },
        ]}
      />,
    );
    expect(screen.getByRole("link", { name: /Stock on hand/ }).getAttribute("href")).toBe(
      "/demo/inventory/stock",
    );
    expect(screen.getAllByRole("link")).toHaveLength(2);
  });

  it("with no card the user may open, says so instead of showing an empty page", () => {
    render(<HubGrid orgSlug="demo" what="inventory" cards={[]} />);
    expect(screen.getByText("You don't have access to inventory.")).toBeTruthy();
    expect(screen.queryAllByRole("link")).toHaveLength(0);
  });
});

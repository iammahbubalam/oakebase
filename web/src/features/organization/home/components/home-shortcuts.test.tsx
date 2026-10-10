import type { Route } from "next";
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { HomeShortcuts } from "./home-shortcuts";

describe("HomeShortcuts", () => {
  afterEach(cleanup);

  it("renders welcome message and shortcut links", () => {
    render(
      <HomeShortcuts
        displayName="Alice"
        orgSlug="acme"
        entries={[
          {
            label: "Inventory",
            href: "/inventory" as Route,
            description: "Stock and warehouses",
            icon: "inventory" as const,
          },
          {
            label: "Purchasing",
            href: "/purchasing" as Route,
            description: "Purchase orders and vendors",
            icon: "purchasing" as const,
          },
        ]}
      />,
    );

    expect(screen.getByText("Welcome, Alice")).toBeTruthy();
    expect(screen.getByText("Inventory")).toBeTruthy();
    expect(screen.getByText("Purchasing")).toBeTruthy();
    expect(screen.queryByText("Complete your company profile")).toBeNull();
  });

  it("renders empty state when no modules are visible", () => {
    render(<HomeShortcuts displayName="Bob" orgSlug="acme" entries={[]} />);

    expect(screen.getByText("No modules are available to your account yet.")).toBeTruthy();
  });

  it("displays company details banner when isDefaultOrganization is true", () => {
    render(
      <HomeShortcuts
        displayName="Charlie"
        orgSlug="acme"
        isDefaultOrganization={true}
        entries={[{ label: "Sales", href: "/sales" as Route, description: "Orders", icon: "sales" as const }]}
      />,
    );

    expect(screen.getByText("Complete your company profile")).toBeTruthy();
    const link = screen.getByRole("link", { name: "Company details" });
    expect(link).toHaveAttribute("href", "/acme/organization");
  });

  it("displays due deliveries when provided", () => {
    render(
      <HomeShortcuts
        displayName="Dana"
        orgSlug="acme"
        entries={[]}
        dueDeliveries={[
          {
            templateId: "tpl-1",
            customerId: "cust-1",
            customerCode: "CUST-001",
            customerName: "Acme Client",
            lines: [{ productId: "prod-1", productName: "Widget", quantity: "5.000000" }],
            orderId: "ord-1",
            orderNo: "SO-1001",
            orderStatus: "CONFIRMED",
          },
        ]}
      />,
    );

    expect(screen.getByText("Today's scheduled deliveries")).toBeTruthy();
    expect(screen.getByText("Acme Client")).toBeTruthy();
    expect(screen.getByText("CUST-001")).toBeTruthy();
    expect(screen.getByText("SO-1001 (CONFIRMED)")).toBeTruthy();
  });
});

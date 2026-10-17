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
            description: "Stock and locations",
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

  it("tomorrow's demand at a glance: the count, what is short, and a way into the full view", () => {
    render(
      <HomeShortcuts
        displayName="Alice"
        orgSlug="acme"
        entries={[]}
        demand={{ date: "2026-10-18", products: 3, places: 2, shortProducts: 1 }}
      />,
    );
    expect(screen.getByText(/3 products across 2 places/)).toBeTruthy();
    expect(screen.getByText("1 product short")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Open the demand" }).getAttribute("href")).toBe(
      "/acme/sales/demand?date=2026-10-18",
    );
  });

  it("says when nothing is short or nothing is wanted; shows no card for someone who may not read sales", () => {
    const { rerender } = render(
      <HomeShortcuts
        displayName="A"
        orgSlug="acme"
        entries={[]}
        demand={{ date: "2026-10-18", products: 2, places: 1, shortProducts: 0 }}
      />,
    );
    expect(screen.getByText("nothing short")).toBeTruthy();
    rerender(
      <HomeShortcuts
        displayName="A"
        orgSlug="acme"
        entries={[]}
        demand={{ date: "2026-10-18", products: 0, places: 0, shortProducts: 0 }}
      />,
    );
    expect(screen.getByText(/Nothing is wanted for tomorrow/)).toBeTruthy();
    rerender(<HomeShortcuts displayName="A" orgSlug="acme" entries={[]} demand={null} />);
    expect(screen.queryByText(/Tomorrow's demand/)).toBeNull();
  });

  it("a scheduled delivery whose customer has a place on the map gets Open in Maps", () => {
    render(
      <HomeShortcuts
        displayName="A"
        orgSlug="acme"
        entries={[]}
        dueDeliveries={[
          {
            templateId: "t1",
            customerId: "c1",
            customerCode: "C1",
            customerName: "Seagull",
            lines: [],
            orderId: null,
            orderNo: null,
            orderStatus: null,
            deliveryPoint: { latitude: "23.780600", longitude: "90.415000" },
          },
          {
            templateId: "t2",
            customerId: "c2",
            customerCode: "C2",
            customerName: "Other",
            lines: [],
            orderId: null,
            orderNo: null,
            orderStatus: null,
          },
        ]}
      />,
    );
    expect(screen.getAllByRole("link", { name: "Open in Maps" })).toHaveLength(1);
  });
});

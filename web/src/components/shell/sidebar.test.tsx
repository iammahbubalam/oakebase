import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { HOME_ENTRY, menuEntry } from "./menu";
import { Sidebar } from "./sidebar.client";

vi.mock("next/navigation", () => ({ usePathname: () => "/demo/catalog/products" }));

// What the server hands the sidebar: already filtered (visibleMenu, tested in features/registry.test.ts).
const entries = [
  HOME_ENTRY,
  menuEntry({ href: "/catalog/products", label: "Products", icon: "products", ready: true, description: "" }),
  menuEntry({ href: "/catalog", label: "Catalog setup", icon: "catalog", description: "" }),
];

describe("Sidebar", () => {
  afterEach(cleanup);

  it("links every entry inside the organization", () => {
    render(<Sidebar entries={entries} orgSlug="demo" />);
    expect(screen.getAllByRole("link").map((a) => a.getAttribute("href"))).toEqual([
      "/demo",
      "/demo/catalog/products",
      "/demo/catalog",
    ]);
  });

  it("marks only the most specific entry as the current page", () => {
    render(<Sidebar entries={entries} orgSlug="demo" />);
    const current = screen.getAllByRole("link").filter((a) => a.getAttribute("aria-current") === "page");
    expect(current.map((a) => a.getAttribute("href"))).toEqual(["/demo/catalog/products"]);
  });

  it("labels screens that are not built yet", () => {
    render(<Sidebar entries={entries} orgSlug="demo" />);
    expect(screen.getByRole("link", { name: /Catalog setup/ }).textContent).toContain("soon");
    expect(screen.getByRole("link", { name: /Products/ }).textContent).not.toContain("soon");
  });
});

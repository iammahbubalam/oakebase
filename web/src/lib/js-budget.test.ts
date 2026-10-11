import { describe, expect, it } from "vitest";
import { BUDGETS, pageType } from "../../scripts/js-budget.mjs";

describe("js budget classification", () => {
  it("login, forms, simple pages and lists each get their own budget", () => {
    expect(pageType("/login")).toBe("login");
    expect(pageType("/[org]/sales/orders/new")).toBe("form");
    expect(pageType("/[org]/customers/[id]/edit")).toBe("form");
    expect(pageType("/[org]/sales/quick-sale")).toBe("form");
    expect(pageType("/[org]/customers/[id]")).toBe("simple");
    expect(pageType("/[org]/sales")).toBe("simple");
    expect(pageType("/[org]/sales/orders")).toBe("list");
    expect(pageType("/[org]/accounting/journal")).toBe("list");
  });

  it("every type has a budget, and a form may weigh more than a list", () => {
    for (const type of ["login", "simple", "list", "form"] as const)
      expect(BUDGETS[type]).toBeGreaterThan(100);
    expect(BUDGETS.form).toBeGreaterThanOrEqual(BUDGETS.list);
  });
});

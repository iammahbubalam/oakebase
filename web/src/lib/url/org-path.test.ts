import { describe, expect, it } from "vitest";
import { orgPath, orgSlug, switchOrganizationPath } from "./org-path";

describe("organization paths", () => {
  it("prefixes a path with the organization", () => {
    expect(orgPath("demo")).toBe("/demo");
    expect(orgPath("demo", "/")).toBe("/demo");
    expect(orgPath("demo", "/catalog/products")).toBe("/demo/catalog/products");
  });

  it("uses the code in lower case", () => {
    expect(orgSlug("DEMO")).toBe("demo");
  });

  it("switches to the same page in another organization, keeping the query", () => {
    expect(switchOrganizationPath("/demo/sales/orders", "?q=milk", "main")).toBe("/main/sales/orders?q=milk");
    expect(switchOrganizationPath("/demo", "", "main")).toBe("/main");
    expect(switchOrganizationPath("/demo/", "", "main")).toBe("/main");
  });

  it("goes to the list, not a foreign record, from a record page", () => {
    const id = "0192a000-0000-7000-8000-000000000001";
    expect(switchOrganizationPath(`/demo/catalog/products/${id}`, "?tab=prices", "main")).toBe(
      "/main/catalog/products",
    );
    expect(switchOrganizationPath(`/demo/catalog/products/${id}/edit`, "", "main")).toBe(
      "/main/catalog/products",
    );
  });
});

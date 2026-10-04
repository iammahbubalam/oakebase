import { describe, expect, it } from "vitest";
import { monthName, toCompanyDetails, type OrganizationView } from "./mappers";

const view: OrganizationView = {
  id: "o1",
  code: "DEMO",
  name: "Padma Distribution Ltd",
  legalName: null,
  bin: "000123456-0101",
  baseCurrency: "BDT",
  fiscalYearStartMonth: 7,
  timezone: "Asia/Dhaka",
  status: "ACTIVE",
  version: 2,
};

describe("company details", () => {
  it("keeps every field the page shows, and the version for the edit", () => {
    expect(toCompanyDetails(view)).toMatchObject({ code: "DEMO", bin: "000123456-0101", version: 2 });
  });

  it("names the fiscal-year start month", () => {
    expect(monthName(7)).toBe("July");
    expect(monthName(1)).toBe("January");
  });
});

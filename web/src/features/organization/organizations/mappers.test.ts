import { describe, expect, it } from "vitest";
import { sortOrganizations, toOrganizationRow, type OrganizationView } from "./mappers";

const view = (over: Partial<OrganizationView>): OrganizationView => ({
  id: "o-1",
  code: "PADMA",
  name: "Padma Distribution",
  legalName: null,
  bin: null,
  baseCurrency: "BDT",
  fiscalYearStartMonth: 7,
  timezone: "Asia/Dhaka",
  status: "ACTIVE",
  version: 3,
  ...over,
});

describe("organization rows", () => {
  it("keeps what the list shows", () => {
    expect(toOrganizationRow(view({}))).toEqual({
      id: "o-1",
      code: "PADMA",
      name: "Padma Distribution",
      legalName: null,
      baseCurrency: "BDT",
      timezone: "Asia/Dhaka",
      status: "ACTIVE",
      version: 3,
    });
  });

  it("lists active companies first, then by code", () => {
    const rows = [
      toOrganizationRow(view({ id: "1", code: "B", status: "ARCHIVED" })),
      toOrganizationRow(view({ id: "2", code: "Z" })),
      toOrganizationRow(view({ id: "3", code: "A" })),
    ];
    expect(sortOrganizations(rows).map((r) => r.code)).toEqual(["A", "Z", "B"]);
  });
});

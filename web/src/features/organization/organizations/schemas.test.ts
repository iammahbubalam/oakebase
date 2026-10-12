import { describe, expect, it } from "vitest";
import { organizationFormDefaults, organizationFormSchema, toCreateOrganizationRequest } from "./schemas";

const valid = () => ({ ...organizationFormDefaults(), code: "ganges", name: "Ganges Foods" });
const issues = (values: object) => {
  const r = organizationFormSchema.safeParse(values);
  return r.success ? [] : r.error.issues.map((i) => String(i.path[0]));
};

describe("new organization form", () => {
  it("starts with Bangladesh's defaults and needs a code and a name", () => {
    expect(organizationFormDefaults()).toMatchObject({
      baseCurrency: "BDT",
      fiscalYearStartMonth: "7",
      timezone: "Asia/Dhaka",
    });
    expect(issues(valid())).toEqual([]);
    expect(issues({ ...valid(), code: "" })).toContain("code");
    expect(issues({ ...valid(), name: "  " })).toContain("name");
  });

  it("the currency is three letters, the month 1 to 12", () => {
    for (const baseCurrency of ["", "BD", "BDTT", "B1T"])
      expect(issues({ ...valid(), baseCurrency })).toContain("baseCurrency");
    for (const fiscalYearStartMonth of ["0", "13", "x"]) {
      expect(issues({ ...valid(), fiscalYearStartMonth })).toContain("fiscalYearStartMonth");
    }
  });

  it("the request has the code upper-cased, the currency in capitals, the month as a number, empty parts left out", () => {
    expect(
      toCreateOrganizationRequest({ ...valid(), baseCurrency: "usd", fiscalYearStartMonth: "1" }),
    ).toEqual({
      code: "GANGES",
      name: "Ganges Foods",
      legalName: undefined,
      bin: undefined,
      baseCurrency: "USD",
      fiscalYearStartMonth: 1,
      timezone: "Asia/Dhaka",
    });
  });
});

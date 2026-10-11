import { describe, expect, it } from "vitest";
import { ACCOUNT_ROLES, defaultNormalBalance, toAccountRows, type AccountView } from "./mappers";

const account = (over: Partial<AccountView> & { id: string; code: string }): AccountView =>
  ({
    organizationId: "org-1",
    name: over.code,
    accountType: "ASSET",
    normalBalance: "DEBIT",
    parentId: null,
    postable: true,
    role: null,
    status: "ACTIVE",
    version: 1,
    ...over,
  }) as AccountView;

describe("toAccountRows", () => {
  it("puts each account's children right after it, by code, with their depth", () => {
    const rows = toAccountRows([
      account({ id: "cash", code: "1110", parentId: "assets" }),
      account({ id: "income", code: "4000", accountType: "INCOME" }),
      account({ id: "assets", code: "1000", postable: false }),
      account({ id: "bank", code: "1120", parentId: "assets" }),
      account({ id: "petty", code: "1111", parentId: "cash" }),
    ]);
    expect(rows.map((r) => [r.code, r.depth])).toEqual([
      ["1000", 0],
      ["1110", 1],
      ["1111", 2],
      ["1120", 1],
      ["4000", 0],
    ]);
  });

  it("codes sort as numbers where they are numbers (900 before 1000)", () => {
    expect(
      toAccountRows([account({ id: "b", code: "1000" }), account({ id: "a", code: "900" })]).map(
        (r) => r.code,
      ),
    ).toEqual(["900", "1000"]);
  });

  it("an account whose parent is not in the list (filtered out) is shown at the top, not dropped", () => {
    const rows = toAccountRows([account({ id: "x", code: "1110", parentId: "hidden-parent" })]);
    expect(rows).toHaveLength(1);
    expect(rows[0]!.depth).toBe(0);
  });

  it("a parent cycle cannot hang the page or repeat a row", () => {
    const rows = toAccountRows([
      account({ id: "a", code: "1", parentId: "b" }),
      account({ id: "b", code: "2", parentId: "a" }),
    ]);
    expect(rows.length).toBeLessThanOrEqual(2);
    expect(new Set(rows.map((r) => r.id)).size).toBe(rows.length);
  });

  it("carries role, status and version for the forms", () => {
    const [row] = toAccountRows([
      account({ id: "ar", code: "1200", role: "AR_CONTROL", status: "ARCHIVED", version: 7 }),
    ]);
    expect(row).toMatchObject({ role: "AR_CONTROL", status: "ARCHIVED", version: 7 });
  });
});

describe("accounts vocabulary", () => {
  it("assets and expenses are debit-normal; the rest credit-normal", () => {
    expect(defaultNormalBalance("ASSET")).toBe("DEBIT");
    expect(defaultNormalBalance("EXPENSE")).toBe("DEBIT");
    for (const type of ["LIABILITY", "EQUITY", "INCOME"] as const)
      expect(defaultNormalBalance(type)).toBe("CREDIT");
  });

  it("every backend role has a plain-words label", () => {
    expect(Object.keys(ACCOUNT_ROLES)).toHaveLength(22);
    for (const label of Object.values(ACCOUNT_ROLES)) expect(label.length).toBeGreaterThan(2);
  });
});

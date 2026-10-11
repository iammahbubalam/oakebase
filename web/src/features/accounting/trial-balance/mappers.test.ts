import { describe, expect, it } from "vitest";
import { movedRows, trialBalanceTotals, type TrialBalanceRow } from "./mappers";

const row = (code: string, debitTotal: string, creditTotal: string): TrialBalanceRow =>
  ({
    accountId: code,
    accountCode: code,
    accountName: code,
    debitTotal,
    creditTotal,
    net: "0",
  }) as TrialBalanceRow;

describe("trial balance", () => {
  it("totals are exact and say whether the books agree", () => {
    expect(
      trialBalanceTotals([row("1", "0.1000", "0"), row("2", "0.2000", "0"), row("3", "0", "0.3000")]),
    ).toEqual({
      debit: "0.3000",
      credit: "0.3000",
      balanced: true,
    });
    expect(trialBalanceTotals([row("1", "10.0000", "0"), row("2", "0", "9.9999")]).balanced).toBe(false);
  });

  it("leaves out accounts that did not move, in code order (numbers as numbers)", () => {
    expect(
      movedRows([row("1000", "5", "0"), row("900", "0", "5"), row("2000", "0", "0")]).map(
        (r) => r.accountCode,
      ),
    ).toEqual(["900", "1000"]);
  });
});

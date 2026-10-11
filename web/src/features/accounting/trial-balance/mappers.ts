import { MONEY_SCALE, compareDecimals, sumDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";

export type TrialBalanceRow = components["schemas"]["TrialBalanceRow"];

/** Both sides of the trial balance, exact, and whether they agree (they must: every entry balances). */
export function trialBalanceTotals(rows: readonly Pick<TrialBalanceRow, "debitTotal" | "creditTotal">[]) {
  const debit = sumDecimals(
    rows.map((r) => r.debitTotal),
    MONEY_SCALE,
  );
  const credit = sumDecimals(
    rows.map((r) => r.creditTotal),
    MONEY_SCALE,
  );
  return { debit, credit, balanced: compareDecimals(debit, credit, MONEY_SCALE) === 0 };
}

/** Accounts in code order, only those that moved (a row of zeros says nothing). */
export function movedRows(rows: readonly TrialBalanceRow[]): TrialBalanceRow[] {
  return rows
    .filter(
      (r) =>
        compareDecimals(r.debitTotal, "0", MONEY_SCALE) !== 0 ||
        compareDecimals(r.creditTotal, "0", MONEY_SCALE) !== 0,
    )
    .sort((a, b) => a.accountCode.localeCompare(b.accountCode, "en", { numeric: true }));
}

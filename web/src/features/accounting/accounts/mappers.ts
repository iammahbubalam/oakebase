import { MONEY_SCALE, formatDecimal, parseDecimal } from "@/domain/decimal";
import type { components } from "@/generated/schema";

export type AccountView = components["schemas"]["AccountView"];
export type AccountType = AccountView["accountType"];
export type NormalBalance = AccountView["normalBalance"];
export type AccountRole = NonNullable<AccountView["role"]>;

export const ACCOUNT_TYPES: Record<AccountType, string> = {
  ASSET: "Asset",
  LIABILITY: "Liability",
  EQUITY: "Equity",
  INCOME: "Income",
  EXPENSE: "Expense",
};

/** Assets and expenses grow with debits; liabilities, equity and income grow with credits. */
export function defaultNormalBalance(type: AccountType): NormalBalance {
  return type === "ASSET" || type === "EXPENSE" ? "DEBIT" : "CREDIT";
}

/** What each role does: which automated posting lands on the account. */
export const ACCOUNT_ROLES: Record<AccountRole, string> = {
  AR_CONTROL: "Customers owe us (receivables)",
  AP_CONTROL: "We owe suppliers (payables)",
  INVENTORY: "Stock on hand",
  GRNI: "Goods received, not invoiced",
  COGS: "Cost of goods sold",
  SALES_REVENUE: "Sales revenue",
  VAT_INPUT: "VAT paid on purchases",
  VAT_OUTPUT: "VAT charged on sales",
  BANK: "Bank",
  CASH: "Cash",
  INVENTORY_GAIN: "Stock count gain",
  INVENTORY_LOSS: "Stock count loss",
  SHARE_CAPITAL: "Share capital",
  SHARE_PREMIUM: "Share premium",
  RETAINED_EARNINGS: "Retained earnings",
  CURRENT_YEAR_EARNINGS: "Current year earnings",
  DRAWINGS: "Drawings",
  SHAREHOLDER_LOAN: "Shareholder loan",
  OPENING_BALANCE_EQUITY: "Opening balance equity",
  FIXED_ASSETS: "Fixed assets",
  ACCUM_DEPRECIATION: "Accumulated depreciation",
  DEPRECIATION_EXPENSE: "Depreciation expense",
};

export type AccountRow = {
  id: string;
  code: string;
  name: string;
  accountType: AccountType;
  normalBalance: NormalBalance;
  parentId: string | null;
  postable: boolean;
  role: AccountRole | null;
  status: AccountView["status"];
  version: number;
  /** How deep it sits under its parents (0 = top level): the list indents by this. */
  depth: number;
};

/**
 * The chart as a tree in reading order: each account's children come right after it, by code, and carry their depth.
 * An account whose parent is not in the list (filtered out, or not visible) is shown at the top level, so nothing
 * disappears. A parent cycle cannot happen (the backend refuses it) but cannot hang the page either.
 */
export function toAccountRows(accounts: readonly AccountView[]): AccountRow[] {
  const byParent = new Map<string | null, AccountView[]>();
  const ids = new Set(accounts.map((a) => a.id));
  for (const account of accounts) {
    const key = account.parentId && ids.has(account.parentId) ? account.parentId : null;
    byParent.set(key, [...(byParent.get(key) ?? []), account]);
  }
  for (const children of byParent.values())
    children.sort((a, b) => a.code.localeCompare(b.code, "en", { numeric: true }));

  const rows: AccountRow[] = [];
  const seen = new Set<string>();
  const walk = (parent: string | null, depth: number) => {
    for (const account of byParent.get(parent) ?? []) {
      if (seen.has(account.id)) continue;
      seen.add(account.id);
      rows.push({
        id: account.id,
        code: account.code,
        name: account.name,
        accountType: account.accountType,
        normalBalance: account.normalBalance,
        parentId: account.parentId,
        postable: account.postable,
        role: account.role ?? null,
        status: account.status,
        version: account.version,
        depth,
      });
      walk(account.id, depth + 1);
    }
  };
  walk(null, 0);
  return rows;
}

/**
 * An account's balance the way an accountant reads it: the backend sends Σ(debit − credit) (a net debit is positive); read against
 * the account's normal side, a cash account holding money and a revenue account that has earned some both read as positive, and
 * a figure on the other side says so. Exact: no `Number`.
 */
export type NaturalBalance = { amount: string; side: "DEBIT" | "CREDIT" | "NONE"; unusual: boolean };

export function naturalBalance(netDebit: string, normal: NormalBalance): NaturalBalance {
  const net = parseDecimal(netDebit, MONEY_SCALE);
  if (net === 0n) return { amount: formatDecimal(0n, MONEY_SCALE), side: "NONE", unusual: false };
  const side = net > 0n ? "DEBIT" : "CREDIT";
  return { amount: formatDecimal(net < 0n ? -net : net, MONEY_SCALE), side, unusual: side !== normal };
}

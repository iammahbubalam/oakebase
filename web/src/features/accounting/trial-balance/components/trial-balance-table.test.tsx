import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import type { TrialBalanceRow } from "../mappers";
import { TrialBalanceTable } from "./trial-balance-table";

afterEach(cleanup);

const row = (code: string, name: string, debitTotal: string, creditTotal: string): TrialBalanceRow =>
  ({
    accountId: `id-${code}`,
    accountCode: code,
    accountName: name,
    accountType: "ASSET",
    normalBalance: "DEBIT",
    debitTotal,
    creditTotal,
    net: "0.0000",
  }) as TrialBalanceRow;

describe("TrialBalanceTable", () => {
  it("says the books agree and links each account to its journal", () => {
    render(
      <TrialBalanceTable
        rows={[row("1100", "Cash", "500.0000", "0.0000"), row("3000", "Capital", "0.0000", "500.0000")]}
        orgSlug="acme"
        currency="BDT"
      />,
    );
    expect(screen.getByText("Debits equal credits.")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Cash" }).getAttribute("href")).toBe(
      "/acme/accounting/journal?accountId=id-1100",
    );
  });

  it("shouts when the books do not agree", () => {
    render(
      <TrialBalanceTable
        rows={[row("1100", "Cash", "500.0000", "0.0000"), row("3000", "Capital", "0.0000", "499.9999")]}
        orgSlug="acme"
        currency="BDT"
      />,
    );
    expect(screen.getByText(/do NOT agree/)).toBeTruthy();
  });

  it("an empty year says nothing was posted", () => {
    render(<TrialBalanceTable rows={[]} orgSlug="acme" currency="BDT" />);
    expect(screen.getByText("Nothing posted")).toBeTruthy();
  });
});

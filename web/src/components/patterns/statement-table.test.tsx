import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { StatementTable, type StatementRow } from "./statement-table";

afterEach(cleanup);

const rows: StatementRow[] = [
  {
    occurredAt: "2026-10-01T10:00:00Z",
    documentLabel: "Sales invoice",
    reference: "JE-1",
    href: "/acme/sales/invoices/i-1" as StatementRow["href"],
    amount: "700.0000",
    amountOutstanding: "400.0000",
    isSettlement: false,
    runningBalance: "700.0000",
  },
  {
    occurredAt: "2026-10-02T10:00:00Z",
    documentLabel: "Customer receipt",
    reference: "JE-2",
    href: null,
    amount: "300.0000",
    amountOutstanding: null,
    isSettlement: true,
    runningBalance: "400.0000",
  },
];

const renderTable = (over: Partial<React.ComponentProps<typeof StatementTable>> = {}) =>
  render(
    <StatementTable rows={rows} currency="BDT" timeZone="Asia/Dhaka" emptyText="Nothing here." {...over} />,
  );

describe("StatementTable", () => {
  it("shows the balance the backend counted after each row", () => {
    const { container } = renderTable();
    const balances = [...container.querySelectorAll("tbody tr")].map((tr) =>
      tr.querySelectorAll("data")[tr.querySelectorAll("data").length - 1]?.getAttribute("value"),
    );
    expect(balances).toEqual(["700.0000", "400.0000"]);
  });

  it("links a row to its document when there is one, and shows the reference as text when there is not", () => {
    renderTable();
    expect(screen.getByRole("link", { name: "JE-1" }).getAttribute("href")).toBe("/acme/sales/invoices/i-1");
    expect(screen.queryByRole("link", { name: "JE-2" })).toBeNull();
    expect(screen.getByText("JE-2")).toBeTruthy();
  });

  it("always shows the backend's balance — also with a start date, where a client-side sum would be wrong (F-004)", () => {
    renderTable();
    expect(screen.getByRole("columnheader", { name: "Balance" })).toBeTruthy();
    expect(screen.queryByText(/running balance is hidden/i)).toBeNull();
  });

  it("an empty statement says so", () => {
    renderTable({ rows: [] });
    expect(screen.getByText("Nothing here.")).toBeTruthy();
  });
});

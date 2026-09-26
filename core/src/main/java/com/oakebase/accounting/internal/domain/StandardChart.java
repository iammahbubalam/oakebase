package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;

import java.util.List;

/**
 * The chart every new organization starts with (core plan 18, C): five headings, and one postable
 * account under them for each {@link AccountRole} an automated flow posts to — so the first
 * purchase or sale posts without a setup step. Codes follow the usual 1xxx–5xxx grouping.
 *
 * <p>A starting point, not a constraint: the company adds, renames and archives accounts freely
 * afterwards. Every role appears exactly once, which {@code StandardChartTest} proves, so a role
 * added to the enum without a line here fails the build.
 */
public final class StandardChart {

    /**
     * One account in the template. A heading has no role and is not postable; {@code parentCode}
     * is null only for the five roots. {@code normalBalance} null takes the type's default — only
     * the two contra accounts set it.
     */
    public record Line(String code, String name, AccountType type, NormalBalance normalBalance,
                       String parentCode, AccountRole role) {

        public boolean postable() {
            return role != null;
        }
    }

    public static final List<Line> LINES = List.of(
            heading("1000", "Assets", AccountType.ASSET, null),
            heading("1100", "Current Assets", AccountType.ASSET, "1000"),
            leaf("1110", "Cash in Hand", AccountType.ASSET, "1100", AccountRole.CASH),
            leaf("1120", "Bank", AccountType.ASSET, "1100", AccountRole.BANK),
            leaf("1200", "Accounts Receivable", AccountType.ASSET, "1100", AccountRole.AR_CONTROL),
            leaf("1300", "Inventory", AccountType.ASSET, "1100", AccountRole.INVENTORY),
            leaf("1400", "VAT Input (Recoverable)", AccountType.ASSET, "1100", AccountRole.VAT_INPUT),
            heading("1500", "Fixed Assets", AccountType.ASSET, "1000"),
            leaf("1510", "Property, Plant and Equipment", AccountType.ASSET, "1500", AccountRole.FIXED_ASSETS),
            new Line("1590", "Accumulated Depreciation", AccountType.ASSET, NormalBalance.CREDIT, "1500",
                    AccountRole.ACCUM_DEPRECIATION),

            heading("2000", "Liabilities", AccountType.LIABILITY, null),
            leaf("2100", "Accounts Payable", AccountType.LIABILITY, "2000", AccountRole.AP_CONTROL),
            leaf("2200", "Goods Received Not Invoiced", AccountType.LIABILITY, "2000", AccountRole.GRNI),
            leaf("2300", "VAT Output Payable", AccountType.LIABILITY, "2000", AccountRole.VAT_OUTPUT),
            leaf("2400", "Shareholder Loan", AccountType.LIABILITY, "2000", AccountRole.SHAREHOLDER_LOAN),

            heading("3000", "Equity", AccountType.EQUITY, null),
            leaf("3100", "Share Capital", AccountType.EQUITY, "3000", AccountRole.SHARE_CAPITAL),
            leaf("3200", "Share Premium", AccountType.EQUITY, "3000", AccountRole.SHARE_PREMIUM),
            leaf("3300", "Retained Earnings", AccountType.EQUITY, "3000", AccountRole.RETAINED_EARNINGS),
            leaf("3400", "Current Year Earnings", AccountType.EQUITY, "3000", AccountRole.CURRENT_YEAR_EARNINGS),
            new Line("3500", "Drawings", AccountType.EQUITY, NormalBalance.DEBIT, "3000", AccountRole.DRAWINGS),
            leaf("3900", "Opening Balance Equity", AccountType.EQUITY, "3000", AccountRole.OPENING_BALANCE_EQUITY),

            heading("4000", "Income", AccountType.INCOME, null),
            leaf("4100", "Sales Revenue", AccountType.INCOME, "4000", AccountRole.SALES_REVENUE),
            leaf("4200", "Inventory Gain", AccountType.INCOME, "4000", AccountRole.INVENTORY_GAIN),

            heading("5000", "Expenses", AccountType.EXPENSE, null),
            leaf("5100", "Cost of Goods Sold", AccountType.EXPENSE, "5000", AccountRole.COGS),
            leaf("5200", "Inventory Loss", AccountType.EXPENSE, "5000", AccountRole.INVENTORY_LOSS),
            leaf("5300", "Depreciation Expense", AccountType.EXPENSE, "5000", AccountRole.DEPRECIATION_EXPENSE));

    private StandardChart() {
    }

    private static Line heading(String code, String name, AccountType type, String parentCode) {
        return new Line(code, name, type, null, parentCode, null);
    }

    private static Line leaf(String code, String name, AccountType type, String parentCode, AccountRole role) {
        return new Line(code, name, type, null, parentCode, role);
    }
}

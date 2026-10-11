import { describe, expect, it } from "vitest";
import type { Session } from "@/domain/access";
import { canAdjustAnywhere, canAdjustAt } from "./inventory/adjustments/policies";
import { canReadInventory, canReadInventoryAt } from "./inventory/stock/policies";
import { canTransferAnywhere, canTransferAt } from "./inventory/transfers/policies";
import { canDirectPurchase, canDirectPurchaseAt } from "./purchasing/direct/policies";
import { canReadPurchasingFinance } from "./purchasing/invoices/policies";
import { canReadPurchasing } from "./purchasing/orders/policies";
import { canReceiveAt } from "./purchasing/receipts/policies";
import {
  canInvoiceAnywhere,
  canInvoiceSales,
  canManageSales,
  canReadSales,
  canReadSalesFinance,
  canReceiveMoney,
  canSellSales,
} from "./sales/orders/policies";

/**
 * The permission matrix the backend enforces (core services): what a store keeper with grants at ONE
 * warehouse may see and do, versus an administrator with grants at the organization. A page that
 * checked the organization only (the 2026-10-09 state) hid everything from the store keeper.
 */
const ORG = "org-1";
const OTHER_ORG = "org-2";
const WH_A = "wh-a";
const WH_B = "wh-b";

const session = (grants: Session["grants"], superAdmin = false): Session => ({
  userId: "u-1",
  displayName: "Test",
  superAdmin,
  organization: { id: ORG, code: "ORG", name: "Org", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
});
const grant = (permission: string, scopeType: "ORGANIZATION" | "BRANCH" | "WAREHOUSE", scopeId: string) => ({
  permission,
  scopeType,
  scopeId,
});

const storeKeeper = session([
  grant("INVENTORY.READ", "WAREHOUSE", WH_A),
  grant("INVENTORY.ADJUST", "WAREHOUSE", WH_A),
  grant("INVENTORY.TRANSFER", "WAREHOUSE", WH_A),
  grant("PURCHASING.READ", "WAREHOUSE", WH_A),
  grant("PURCHASING.RECEIVE", "WAREHOUSE", WH_A),
  grant("PURCHASING.DIRECT_PURCHASE", "WAREHOUSE", WH_A),
  grant("SALES.READ", "WAREHOUSE", WH_A),
  grant("SALES.SELL", "WAREHOUSE", WH_A),
]);
const admin = session([
  grant("INVENTORY.READ", "ORGANIZATION", ORG),
  grant("INVENTORY.ADJUST", "ORGANIZATION", ORG),
  grant("PURCHASING.READ", "ORGANIZATION", ORG),
  grant("PURCHASING.RECEIVE", "ORGANIZATION", ORG),
  grant("SALES.READ", "ORGANIZATION", ORG),
  grant("SALES.SELL", "ORGANIZATION", ORG),
  grant("SALES.MANAGE", "ORGANIZATION", ORG),
]);

describe("a store keeper with grants at one warehouse", () => {
  it("gets in: the pages open (they used to say 'no permission')", () => {
    expect(canReadInventory(storeKeeper, ORG)).toBe(true);
    expect(canReadPurchasing(storeKeeper, ORG)).toBe(true);
    expect(canReadSales(storeKeeper, ORG)).toBe(true);
    expect(canAdjustAnywhere(storeKeeper, ORG)).toBe(true);
    expect(canTransferAnywhere(storeKeeper, ORG)).toBe(true);
    expect(canDirectPurchase(storeKeeper, ORG)).toBe(true);
  });

  it("acts only in their own warehouse", () => {
    for (const check of [
      canReadInventoryAt,
      canAdjustAt,
      canTransferAt,
      canDirectPurchaseAt,
      canReceiveAt,
      canSellSales,
    ]) {
      expect(check(storeKeeper, ORG, WH_A)).toBe(true);
      expect(check(storeKeeper, ORG, WH_B)).toBe(false);
    }
  });

  it("does not get the money documents or organization-level commands", () => {
    expect(canReadPurchasingFinance(storeKeeper, ORG)).toBe(false); // invoices, payments, statements: organization only
    expect(canManageSales(storeKeeper, ORG)).toBe(false); // cancel/close
  });

  it("gets nothing in another organization", () => {
    expect(canReadInventory(storeKeeper, OTHER_ORG)).toBe(false);
    expect(canReadSales(storeKeeper, OTHER_ORG)).toBe(false);
  });
});

describe("an administrator with organization grants", () => {
  it("covers every warehouse and the money documents", () => {
    expect(canReadInventoryAt(admin, ORG, WH_A)).toBe(true);
    expect(canReadInventoryAt(admin, ORG, WH_B)).toBe(true);
    expect(canSellSales(admin, ORG, WH_B)).toBe(true);
    expect(canReadPurchasingFinance(admin, ORG)).toBe(true);
    expect(canManageSales(admin, ORG)).toBe(true);
  });

  it("but only what was granted", () => {
    expect(canTransferAnywhere(admin, ORG)).toBe(false);
    expect(canDirectPurchase(admin, ORG)).toBe(false);
  });
});

describe("a branch grant does not cover warehouses (they hang off the organization)", () => {
  const branchOnly = session([grant("INVENTORY.READ", "BRANCH", "br-1")]);
  it("opens the page, but no warehouse is readable", () => {
    expect(canReadInventory(branchOnly, ORG)).toBe(true);
    expect(canReadInventoryAt(branchOnly, ORG, WH_A)).toBe(false);
  });
});

describe("a super admin may do everything", () => {
  const root = session([], true);
  it("everywhere", () => {
    expect(canTransferAt(root, ORG, WH_B)).toBe(true);
    expect(canReadPurchasingFinance(root, ORG)).toBe(true);
  });
});

describe("sales money documents (invoices, customer receipts) are organization-level", () => {
  it("a store keeper with warehouse-only grants cannot read, invoice or receive money", () => {
    expect(canReadSalesFinance(storeKeeper, ORG)).toBe(false);
    expect(canInvoiceAnywhere(storeKeeper, ORG)).toBe(false);
    expect(canInvoiceSales(storeKeeper, ORG, WH_A)).toBe(false);
    expect(canReceiveMoney(storeKeeper, ORG)).toBe(false);
  });

  it("invoicing needs the organization read AND selling from the delivery's warehouse", () => {
    const cashier = session([
      grant("SALES.READ", "ORGANIZATION", ORG),
      grant("SALES.SELL", "WAREHOUSE", WH_A),
    ]);
    expect(canInvoiceSales(cashier, ORG, WH_A)).toBe(true);
    expect(canInvoiceSales(cashier, ORG, WH_B)).toBe(false);
    expect(canInvoiceAnywhere(cashier, ORG)).toBe(true);
  });

  it("receiving money is its own permission", () => {
    const accountant = session([
      grant("SALES.READ", "ORGANIZATION", ORG),
      grant("SALES.RECEIVE", "ORGANIZATION", ORG),
    ]);
    expect(canReceiveMoney(accountant, ORG)).toBe(true);
    expect(canReceiveMoney(admin, ORG)).toBe(false); // the admin fixture was not granted SALES.RECEIVE
    expect(canInvoiceAnywhere(accountant, ORG)).toBe(false); // READ alone does not let you sell
  });
});

import { describe, expect, it } from "vitest";
import type { Grant, Session, Structure } from "@/domain/access";
import { canAdjustAnywhere, canAdjustAt } from "./inventory/adjustments/policies";
import { canReadInventory, canReadInventoryAt } from "./inventory/stock/policies";
import {
  canOpenTransferAnywhere,
  canReceiveAt as canReceiveTransferAt,
  canRequestInto,
  canSendFrom,
  canUseTransfersAnywhere,
} from "./inventory/transfers/policies";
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
 * The permission matrix the backend enforces (guide §4), seen through each screen's policy: what a person with grants at ONE place
 * may see and do, what a regional manager holding an org unit reaches, and what an administrator holding the organization reaches.
 * A policy that looked at the organization only (the 2026-10-09 state) hid everything from the store keeper; one that ignored the
 * tree would hide a regional manager's shops.
 */
const ORG = "org-1";
const OTHER_ORG = "org-2";
const CENTRAL = "central";
const SHOP_A = "shop-a";
const SHOP_A_BACK = "shop-a-back";
const SHOP_B = "shop-b";

const structure: Structure = {
  organizationId: ORG,
  orgUnits: new Map([
    ["region-north", { parentOrgUnitId: null }],
    ["region-south", { parentOrgUnitId: null }],
  ]),
  locations: new Map([
    [CENTRAL, { parentLocationId: null, effectiveOrgUnitId: "region-north" }],
    [SHOP_A, { parentLocationId: null, effectiveOrgUnitId: "region-north" }],
    [SHOP_A_BACK, { parentLocationId: SHOP_A, effectiveOrgUnitId: "region-north" }],
    [SHOP_B, { parentLocationId: null, effectiveOrgUnitId: "region-south" }],
  ]),
};

const session = (grants: Grant[], superAdmin = false): Session => ({
  userId: "u-1",
  displayName: "Test",
  superAdmin,
  organization: { id: ORG, code: "ORG", name: "Org", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  structure,
});
const grant = (permission: string, scopeType: Grant["scopeType"], scopeId: string): Grant => ({
  permission,
  scopeType,
  scopeId,
});
const at = (scopeType: Grant["scopeType"], scopeId: string, ...permissions: string[]) =>
  permissions.map((permission) => grant(permission, scopeType, scopeId));

const storeKeeper = session(
  at(
    "LOCATION",
    CENTRAL,
    "INVENTORY.READ",
    "INVENTORY.ADJUST",
    "INVENTORY.TRANSFER_RECEIVE",
    "PURCHASING.READ",
    "PURCHASING.RECEIVE",
    "PURCHASING.DIRECT_PURCHASE",
    "SALES.READ",
    "SALES.SELL",
  ),
);
const regionalManager = session(
  at("ORG_UNIT", "region-north", "INVENTORY.READ", "SALES.READ", "SALES.SELL", "SALES.MANAGE"),
);
const admin = session(
  at(
    "ORGANIZATION",
    ORG,
    "INVENTORY.READ",
    "INVENTORY.ADJUST",
    "PURCHASING.READ",
    "PURCHASING.RECEIVE",
    "SALES.READ",
    "SALES.SELL",
    "SALES.MANAGE",
  ),
);

describe("a store keeper with grants at one place", () => {
  it("gets in: the pages open (they used to say 'no permission')", () => {
    expect(canReadInventory(storeKeeper, ORG)).toBe(true);
    expect(canReadPurchasing(storeKeeper, ORG)).toBe(true);
    expect(canReadSales(storeKeeper, ORG)).toBe(true);
    expect(canAdjustAnywhere(storeKeeper, ORG)).toBe(true);
    expect(canUseTransfersAnywhere(storeKeeper, ORG)).toBe(true);
    expect(canDirectPurchase(storeKeeper, ORG)).toBe(true);
  });

  it("acts only at their own place", () => {
    for (const check of [
      canReadInventoryAt,
      canAdjustAt,
      canReceiveTransferAt,
      canDirectPurchaseAt,
      canReceiveAt,
      canSellSales,
    ]) {
      expect(check(storeKeeper, ORG, CENTRAL)).toBe(true);
      expect(check(storeKeeper, ORG, SHOP_A)).toBe(false);
      expect(check(storeKeeper, ORG, SHOP_B)).toBe(false);
    }
  });

  it("holds only the transfer permission they were given — no more", () => {
    expect(canRequestInto(storeKeeper, ORG, CENTRAL)).toBe(false);
    expect(canSendFrom(storeKeeper, ORG, CENTRAL)).toBe(false);
    expect(canOpenTransferAnywhere(storeKeeper, ORG)).toBe(false); // receiving alone does not start a transfer
  });

  it("does not get the money documents or the administrative commands", () => {
    expect(canReadPurchasingFinance(storeKeeper, ORG)).toBe(false); // invoices, payments, statements: organization only
    expect(canManageSales(storeKeeper, ORG, CENTRAL)).toBe(false); // cancel/close
  });

  it("gets nothing in another organization", () => {
    expect(canReadInventory(storeKeeper, OTHER_ORG)).toBe(false);
    expect(canReadSales(storeKeeper, OTHER_ORG)).toBe(false);
  });
});

describe("reading is not receiving", () => {
  it("a person who may only read purchasing at a place cannot receive goods or buy direct there", () => {
    const reader = session(at("LOCATION", CENTRAL, "PURCHASING.READ", "INVENTORY.READ"));
    expect(canReadPurchasing(reader, ORG)).toBe(true);
    expect(canReceiveAt(reader, ORG, CENTRAL)).toBe(false);
    expect(canDirectPurchaseAt(reader, ORG, CENTRAL)).toBe(false);
    expect(canAdjustAt(reader, ORG, CENTRAL)).toBe(false);
  });
});

describe("a regional manager holding an org unit", () => {
  it("reaches every place under the unit — a shop, and the room inside it — and no other region", () => {
    for (const place of [CENTRAL, SHOP_A, SHOP_A_BACK]) {
      expect(canReadInventoryAt(regionalManager, ORG, place)).toBe(true);
      expect(canSellSales(regionalManager, ORG, place)).toBe(true);
      expect(canManageSales(regionalManager, ORG, place)).toBe(true);
    }
    expect(canReadInventoryAt(regionalManager, ORG, SHOP_B)).toBe(false);
    expect(canSellSales(regionalManager, ORG, SHOP_B)).toBe(false);
  });

  it("is offered the action when the tree cannot be read, and the server decides", () => {
    const blind = { ...regionalManager, structure: null };
    expect(canSellSales(blind, ORG, SHOP_B)).toBe(true);
  });
});

describe("an administrator with organization grants", () => {
  it("covers every place and the money documents", () => {
    expect(canReadInventoryAt(admin, ORG, CENTRAL)).toBe(true);
    expect(canReadInventoryAt(admin, ORG, SHOP_B)).toBe(true);
    expect(canSellSales(admin, ORG, SHOP_B)).toBe(true);
    expect(canReadPurchasingFinance(admin, ORG)).toBe(true);
    expect(canManageSales(admin, ORG, SHOP_A)).toBe(true);
  });

  it("but only what was granted", () => {
    expect(canUseTransfersAnywhere(admin, ORG)).toBe(false);
    expect(canDirectPurchase(admin, ORG)).toBe(false);
  });
});

describe("a super admin may do everything", () => {
  const root = session([], true);
  it("everywhere", () => {
    expect(canSendFrom(root, ORG, SHOP_B)).toBe(true);
    expect(canReadPurchasingFinance(root, ORG)).toBe(true);
  });
});

describe("sales money documents", () => {
  it("a store keeper holding no money permission cannot invoice or receive money", () => {
    expect(canReadSalesFinance(storeKeeper, ORG)).toBe(true); // reading sales is reading its documents
    expect(canInvoiceSales(storeKeeper, ORG, CENTRAL)).toBe(true); // read + sell at that place
    expect(canInvoiceSales(storeKeeper, ORG, SHOP_A)).toBe(false);
    expect(canReceiveMoney(storeKeeper, ORG, CENTRAL)).toBe(false);
  });

  it("invoicing needs reading AND selling at the delivery's place", () => {
    const cashier = session([
      grant("SALES.READ", "ORGANIZATION", ORG),
      grant("SALES.SELL", "LOCATION", SHOP_A),
    ]);
    expect(canInvoiceSales(cashier, ORG, SHOP_A)).toBe(true);
    expect(canInvoiceSales(cashier, ORG, SHOP_B)).toBe(false);
    expect(canInvoiceAnywhere(cashier, ORG)).toBe(true);
  });

  it("selling without reading the delivery is not enough to invoice it", () => {
    const sellOnly = session(at("LOCATION", SHOP_A, "SALES.SELL"));
    expect(canSellSales(sellOnly, ORG, SHOP_A)).toBe(true);
    expect(canInvoiceSales(sellOnly, ORG, SHOP_A)).toBe(false);
  });

  it("receiving money is its own permission, at the place", () => {
    const accountant = session([
      grant("SALES.READ", "ORGANIZATION", ORG),
      grant("SALES.RECEIVE", "LOCATION", SHOP_A),
    ]);
    expect(canReceiveMoney(accountant, ORG, SHOP_A)).toBe(true);
    expect(canReceiveMoney(accountant, ORG, SHOP_B)).toBe(false);
    expect(canReceiveMoney(admin, ORG, SHOP_A)).toBe(false); // the admin fixture was not granted SALES.RECEIVE
    expect(canInvoiceAnywhere(accountant, ORG)).toBe(false); // READ alone does not let you sell
  });
});

describe("the two ends of a transfer are separate keys", () => {
  const branchManager = session(
    at("LOCATION", SHOP_A, "INVENTORY.TRANSFER_REQUEST", "INVENTORY.TRANSFER_RECEIVE"),
  );
  const warehouseManager = session(at("LOCATION", CENTRAL, "INVENTORY.TRANSFER_DISPATCH"));

  it("the receiving end asks and confirms; the sending end sends", () => {
    expect(canRequestInto(branchManager, ORG, SHOP_A)).toBe(true);
    expect(canReceiveTransferAt(branchManager, ORG, SHOP_A)).toBe(true);
    expect(canSendFrom(branchManager, ORG, SHOP_A)).toBe(false);
    expect(canSendFrom(warehouseManager, ORG, CENTRAL)).toBe(true);
    expect(canRequestInto(warehouseManager, ORG, CENTRAL)).toBe(false);
  });

  it("neither reaches the other's place", () => {
    expect(canRequestInto(branchManager, ORG, SHOP_B)).toBe(false);
    expect(canSendFrom(warehouseManager, ORG, SHOP_A)).toBe(false);
  });
});

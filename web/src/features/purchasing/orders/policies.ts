import { can, canAnywhere, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canManagePurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

export function canApprovePurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_APPROVE, { type: "ORGANIZATION", id: organizationId });
}

/**
 * May see purchasing at all: `PURCHASING.READ` at the organization **or at any warehouse** — a store
 * keeper reads the purchase orders, receipts and direct purchases of their own warehouse
 * (core `PurchaseOrderService`, `GoodsReceiptService`, `DirectPurchaseService`). The backend returns
 * only what they may see.
 */
export function canReadPurchasing(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.PURCHASING_READ, organizationId);
}

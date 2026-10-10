import type { POStatus } from "./mappers";

export type PurchaseOrderCommand = "approve" | "cancel" | "close";

/** What each command is called, asks, and says when done. */
export const PURCHASE_ORDER_COMMAND = {
  approve: {
    label: "Approve order",
    title: "Approve order?",
    verb: "Approve",
    destructive: false,
    consequence: "An approved order can be received against. Its lines can no longer be changed.",
    done: "approved",
  },
  cancel: {
    label: "Cancel order",
    title: "Cancel order?",
    verb: "Cancel order",
    destructive: true,
    consequence:
      "A cancelled order cannot be received or reopened. An order that already received goods cannot be cancelled — close it instead.",
    done: "cancelled",
  },
  close: {
    label: "Close order",
    title: "Close order?",
    verb: "Close order",
    destructive: false,
    consequence:
      "Closing stops further receipts: whatever was not delivered will not be received on this order.",
    done: "closed",
  },
} as const satisfies Record<
  PurchaseOrderCommand,
  { label: string; title: string; verb: string; destructive: boolean; consequence: string; done: string }
>;

/**
 * Which commands the status allows — a mirror of `PurchaseOrder.approve/cancel/close` (core
 * `purchasing/internal/domain/PurchaseOrder.java`): approve a DRAFT; cancel a DRAFT or APPROVED; close a
 * PARTIALLY_RECEIVED. Only hides buttons; the backend still decides.
 */
export function purchaseOrderCommands(status: POStatus): PurchaseOrderCommand[] {
  switch (status) {
    case "DRAFT":
      return ["approve", "cancel"];
    case "APPROVED":
      return ["cancel"];
    case "PARTIALLY_RECEIVED":
      return ["close"];
    case "RECEIVED":
    case "CANCELLED":
    case "CLOSED":
      return [];
    default: {
      const unknown: never = status;
      return unknown;
    }
  }
}

/** Goods can be received against an approved or partly received order only (`GoodsReceiptService`). */
export function canReceiveStatus(status: POStatus): boolean {
  return status === "APPROVED" || status === "PARTIALLY_RECEIVED";
}

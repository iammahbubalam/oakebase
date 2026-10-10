import type { SOStatus, SalesOrder } from "./mappers";

export type SalesOrderCommand = "confirm" | "cancel" | "close";

/** What each command is called, asks, and says when done. The wording of the consequence is the backend's rule. */
export const SALES_ORDER_COMMAND = {
  confirm: {
    label: "Confirm order",
    title: "Confirm order?",
    verb: "Confirm",
    destructive: false,
    consequence:
      "Confirming checks the customer's credit limit and reserves stock for every line. If either fails, the order stays a draft.",
    done: "confirmed",
  },
  cancel: {
    label: "Cancel order",
    title: "Cancel order?",
    verb: "Cancel order",
    destructive: true,
    consequence: "Cancelling releases any reserved stock. A cancelled order cannot be reopened.",
    done: "cancelled",
  },
  close: {
    label: "Close order",
    title: "Close order?",
    verb: "Close order",
    destructive: false,
    consequence:
      "Closing releases the stock still reserved for undelivered quantities and stops further deliveries.",
    done: "closed",
  },
} as const satisfies Record<
  SalesOrderCommand,
  { label: string; title: string; verb: string; destructive: boolean; consequence: string; done: string }
>;

/**
 * Which commands the order's status allows — a mirror of `SalesOrder.confirm/cancel/close`
 * (core `sales/internal/domain/SalesOrder.java`): confirm only a DRAFT; cancel a DRAFT or CONFIRMED;
 * close only a PARTIALLY_DELIVERED. It only hides buttons; the backend still decides.
 */
export function salesOrderCommands(status: SOStatus): SalesOrderCommand[] {
  switch (status) {
    case "DRAFT":
      return ["confirm", "cancel"];
    case "CONFIRMED":
      return ["cancel"];
    case "PARTIALLY_DELIVERED":
      return ["close"];
    case "DELIVERED":
    case "CLOSED":
    case "CANCELLED":
      return [];
    default: {
      const unknown: never = status;
      return unknown;
    }
  }
}

/** Line numbers that have no price yet — such an order cannot be confirmed (`SALES.PRICE_REQUIRED`). */
export function unpricedLineNumbers(
  lines: readonly Pick<SalesOrder["lines"][number], "lineNo" | "unitPrice">[],
): number[] {
  return lines
    .filter((line) => line.unitPrice === null || line.unitPrice === undefined)
    .map((line) => line.lineNo);
}

/** Goods can be delivered against a confirmed or partly delivered order only (`SalesOrder.recordDelivery`). */
export function canDeliverStatus(status: SOStatus): boolean {
  return status === "CONFIRMED" || status === "PARTIALLY_DELIVERED";
}

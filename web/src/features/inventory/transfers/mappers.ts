import type { Session } from "@/domain/access";
import { compareDecimals, QUANTITY_SCALE } from "@/domain/decimal";
import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";
import { canReceiveAt, canRequestInto, canSendFrom } from "./policies";

export type StockTransfer = components["schemas"]["StockTransferView"];
export type TransferStatus = StockTransfer["status"];
export type TransferLine = StockTransfer["lines"][number];

export const TRANSFER_STATUS = {
  REQUESTED: { label: "Requested", tone: "warning" },
  DISPATCHED: { label: "On the way", tone: "info" },
  RECEIVED: { label: "Received", tone: "success" },
  REJECTED: { label: "Refused", tone: "danger" },
  CANCELLED: { label: "Cancelled", tone: "neutral" },
} as const satisfies Record<TransferStatus, StatusMeta>;

/** Statuses the list filter offers, in the order stock travels. */
export const TRANSFER_STATUSES = ["REQUESTED", "DISPATCHED", "RECEIVED", "REJECTED", "CANCELLED"] as const;

export type TransferRow = {
  id: string;
  transferNo: string;
  status: TransferStatus;
  from: { id: string; code: string; name: string };
  to: { id: string; code: string; name: string };
  lineCount: number;
  occurredAt: string;
};

export function toTransferRow(view: StockTransfer): TransferRow {
  return {
    id: view.id,
    transferNo: view.transferNo,
    status: view.status,
    from: view.from,
    to: view.to,
    lineCount: view.lines.length,
    occurredAt: view.occurredAt,
  };
}

/** What each end of a transfer is called, once: `Mirpur shop (MIR)`. */
export function placeLabel(place: { name: string; code: string }): string {
  return `${place.name} (${place.code})`;
}

/** What this person can do with the transfer now — the mirror of the backend's state machine and scopes (rule F3: hides only). */
export type TransferActions = { dispatch: boolean; reject: boolean; cancel: boolean; receive: boolean };

export function transferActions(
  session: Session,
  organizationId: string,
  transfer: StockTransfer,
): TransferActions {
  const requested = transfer.status === "REQUESTED";
  return {
    dispatch: requested && canSendFrom(session, organizationId, transfer.from.id),
    reject: requested && canSendFrom(session, organizationId, transfer.from.id),
    cancel: requested && canRequestInto(session, organizationId, transfer.to.id),
    receive: transfer.status === "DISPATCHED" && canReceiveAt(session, organizationId, transfer.to.id),
  };
}

/** Lines that actually left (a requested line the sender did not send has no dispatched quantity). */
export function dispatchedLines(transfer: StockTransfer): TransferLine[] {
  return transfer.lines.filter(
    (line) =>
      line.dispatchedQuantity !== null && compareDecimals(line.dispatchedQuantity, "0", QUANTITY_SCALE) > 0,
  );
}

/** Whether any line came up short on arrival. */
export function hasShortage(transfer: StockTransfer): boolean {
  return transfer.lines.some((line) => compareDecimals(line.shortageQuantity, "0", QUANTITY_SCALE) > 0);
}

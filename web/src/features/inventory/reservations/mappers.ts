import type { components } from "@/generated/schema";

export type StockReservationListView = components["schemas"]["StockReservationListView"];
export type ReservationStatus = StockReservationListView["status"];

export const RESERVATION_STATUS: Record<
  ReservationStatus,
  { label: string; tone: "success" | "neutral" | "danger" }
> = {
  ACTIVE: { label: "Active", tone: "success" },
  CONSUMED: { label: "Delivered", tone: "neutral" },
  RELEASED: { label: "Released", tone: "neutral" },
  EXPIRED: { label: "Expired", tone: "danger" },
};

export type ReservationRow = {
  id: string;
  productId: string;
  batchId: string | null;
  quantity: string;
  quantityConsumed: string;
  remaining: string;
  sourceDocType: string;
  sourceDocId: string;
  status: ReservationStatus;
  expiresAt: string;
};

export function toReservationRow(view: StockReservationListView): ReservationRow {
  return {
    id: view.id,
    productId: view.productId,
    batchId: view.batchId,
    quantity: view.quantity,
    quantityConsumed: view.quantityConsumed,
    remaining: view.remaining,
    sourceDocType: view.sourceDocType,
    sourceDocId: view.sourceDocId,
    status: view.status,
    expiresAt: view.expiresAt,
  };
}

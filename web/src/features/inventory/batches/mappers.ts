import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";

export type BatchView = components["schemas"]["BatchView"];

export type BatchStatus = BatchView["status"];

export const BATCH_STATUS: Record<BatchStatus, StatusMeta> = {
  ACTIVE: { label: "Active", tone: "success" },
  EXPIRED: { label: "Expired", tone: "danger" },
  BLOCKED: { label: "Blocked", tone: "neutral" },
};

export type BatchRow = {
  id: string;
  productId: string;
  batchNo: string;
  manufacturedOn: string | null;
  expiresOn: string | null;
  status: BatchStatus;
  version: number;
};

export function toBatchRow(view: BatchView): BatchRow {
  return {
    id: view.id,
    productId: view.productId,
    batchNo: view.batchNo,
    manufacturedOn: view.manufacturedOn,
    expiresOn: view.expiresOn,
    status: view.status,
    version: view.version,
  };
}

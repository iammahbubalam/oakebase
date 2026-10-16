import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { batchesKeys } from "../batches/keys";
import { transfersKeys } from "./keys";
import {
  toDispatchRequest,
  toOpenTransferRequest,
  toReceiveRequest,
  type DispatchFormValues,
  type OpenTransferFormValues,
  type ReceiveFormValues,
} from "./schemas";

/** Everything a transfer can change: the list and detail, the balances, the ledger and batch quantities. */
function afterTransfer(organizationId: string) {
  return () => [
    transfersKeys.all(organizationId),
    transfersKeys.balances(organizationId),
    transfersKeys.movements(organizationId),
    batchesKeys.all(organizationId),
  ];
}

/** Ask for stock (`REQUEST`) or send it (`SEND`). One Idempotency-Key per open form: a retried *Save* replays. */
export function useOpenTransfer(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: OpenTransferFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/stock-transfers", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toOpenTransferRequest(values, timeZone),
        }),
      ),
    invalidates: afterTransfer(organizationId),
    refresh: true,
  });
}

export function useDispatchTransfer(organizationId: string, id: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: DispatchFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/stock-transfers/{id}/dispatch", {
          params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
          body: toDispatchRequest(values, timeZone),
        }),
      ),
    invalidates: afterTransfer(organizationId),
    refresh: true,
  });
}

export function useReceiveTransfer(organizationId: string, id: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: ReceiveFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/stock-transfers/{id}/receive", {
          params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
          body: toReceiveRequest(values, timeZone),
        }),
      ),
    invalidates: afterTransfer(organizationId),
    refresh: true,
  });
}

/** Refuse a request (the sender) or withdraw it (the requester): no body, the transfer just ends. */
export function useEndTransfer(organizationId: string, id: string) {
  return useApiMutation({
    call: (how: "reject" | "cancel", { idempotencyKey }) =>
      unwrap(
        how === "reject"
          ? api.POST("/api/v1/stock-transfers/{id}/reject", {
              params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
            })
          : api.POST("/api/v1/stock-transfers/{id}/cancel", {
              params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
            }),
      ),
    invalidates: afterTransfer(organizationId),
    refresh: true,
  });
}

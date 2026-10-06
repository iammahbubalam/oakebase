"use client"; // order commands trigger state transitions with interactive confirmation

import { CheckCircle2Icon, XCircleIcon, LockIcon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { useApprovePurchaseOrder, useCancelPurchaseOrder, useClosePurchaseOrder } from "../mutations";
import type { PurchaseOrderDetail } from "../mappers";

export function OrderCommands({
  order,
  organizationId,
}: {
  order: PurchaseOrderDetail;
  organizationId: string;
}) {
  const approve = useApprovePurchaseOrder(organizationId, order.id);
  const cancel = useCancelPurchaseOrder(organizationId, order.id);
  const close = useClosePurchaseOrder(organizationId, order.id);

  const isDraft = order.status === "DRAFT";
  const isApproved = order.status === "APPROVED";

  return (
    <div className="flex gap-2">
      {isDraft && (
        <ConfirmDialog
          title="Approve order?"
          confirmLabel="Approve"
          trigger={<Button size="sm">Approve order</Button>}
          onConfirm={async () => {
            await approve.mutateAsync();
            toast.success("Order approved");
          }}
        >
          Confirm approval of purchase order {order.poNo}.
        </ConfirmDialog>
      )}
      {(isDraft || isApproved) && (
        <ConfirmDialog
          title="Cancel order?"
          confirmLabel="Cancel order"
          destructive
          trigger={
            <Button size="sm" variant="outline" className="text-destructive">
              <XCircleIcon data-icon="inline-start" /> Cancel
            </Button>
          }
          onConfirm={async () => {
            await cancel.mutateAsync();
            toast.success("Order cancelled");
          }}
        >
          Confirm cancellation of purchase order {order.poNo}.
        </ConfirmDialog>
      )}
      {order.status === "PARTIALLY_RECEIVED" && (
        <ConfirmDialog
          title="Close order?"
          confirmLabel="Close order"
          trigger={
            <Button size="sm" variant="outline">
              <LockIcon data-icon="inline-start" /> Close
            </Button>
          }
          onConfirm={async () => {
            await close.mutateAsync();
            toast.success("Order closed");
          }}
        >
          Close order {order.poNo} and stop further receipts.
        </ConfirmDialog>
      )}
    </div>
  );
}

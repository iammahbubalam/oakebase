"use client";

import { useConfirmSalesOrder, useCancelSalesOrder, useCloseSalesOrder } from "../mutations";
import { Button } from "@/components/ui/button";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { toast } from "sonner";
import { XCircleIcon, LockIcon } from "lucide-react";
import type { SalesOrderDetail } from "../mappers";

export function OrderCommands({
  order,
  organizationId,
}: {
  order: SalesOrderDetail;
  organizationId: string;
}) {
  const confirm = useConfirmSalesOrder(organizationId, order.id);
  const cancel = useCancelSalesOrder(organizationId, order.id);
  const close = useCloseSalesOrder(organizationId, order.id);

  const isDraft = order.status === "DRAFT";
  const isConfirmed = order.status === "CONFIRMED";
  const isPartiallyDelivered = order.status === "PARTIALLY_DELIVERED";

  return (
    <div className="flex gap-2">
      {isDraft && (
        <ConfirmDialog
          title="Confirm order?"
          confirmLabel="Confirm"
          trigger={<Button size="sm">Confirm order</Button>}
          onConfirm={async () => {
            await confirm.mutateAsync();
            toast.success("Order confirmed");
          }}
        >
          Confirming this sales order will check customer credit and synchronously reserve inventory.
        </ConfirmDialog>
      )}

      {(isDraft || isConfirmed) && (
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
          Confirm cancellation of sales order {order.orderNo}.
        </ConfirmDialog>
      )}

      {isPartiallyDelivered && (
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
          Close sales order {order.orderNo} to release any remaining reservations and stop further deliveries.
        </ConfirmDialog>
      )}
    </div>
  );
}

"use client"; // command buttons open a confirmation and run a mutation

import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { PURCHASE_ORDER_COMMAND, purchaseOrderCommands, type PurchaseOrderCommand } from "../commands";
import type { POStatus } from "../mappers";
import { usePurchaseOrderCommand } from "../mutations";

/**
 * The commands this order's status allows (`purchaseOrderCommands`) that the user may use: approving
 * needs `PURCHASING.APPROVE`, cancelling and closing `PURCHASING.MANAGE`, both at the organization. A
 * refusal from the backend is shown inside the dialog and the order stays as it was.
 */
export function OrderCommands({
  organizationId,
  order,
  canApprove,
  canManage,
}: {
  organizationId: string;
  order: { id: string; poNo: string; status: POStatus };
  canApprove: boolean;
  canManage: boolean;
}) {
  const command = usePurchaseOrderCommand(organizationId, order.id);
  const allowed = purchaseOrderCommands(order.status).filter((name) =>
    name === "approve" ? canApprove : canManage,
  );
  if (allowed.length === 0) return null;

  return (
    <>
      {allowed.map((name: PurchaseOrderCommand) => {
        const meta = PURCHASE_ORDER_COMMAND[name];
        return (
          <ConfirmDialog
            key={name}
            title={meta.title}
            confirmLabel={meta.verb}
            destructive={meta.destructive}
            trigger={
              <Button size="sm" variant={name === "approve" ? "default" : "outline"}>
                {meta.label}
              </Button>
            }
            onConfirm={async () => {
              await command.mutateAsync(name);
              toast.success(`${order.poNo} ${meta.done}`);
            }}
          >
            {meta.consequence}
          </ConfirmDialog>
        );
      })}
    </>
  );
}

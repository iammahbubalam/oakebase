"use client"; // command buttons open a confirmation and run a mutation

import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { SALES_ORDER_COMMAND, salesOrderCommands, type SalesOrderCommand } from "../commands";
import type { SOStatus } from "../mappers";
import { useSalesOrderCommand } from "../mutations";

/**
 * The commands this order's status allows (`salesOrderCommands`) that the user may use: confirming
 * needs `SALES.SELL` at the order's warehouse, cancelling and closing `SALES.MANAGE` at the
 * organization. A refusal from the backend is shown inside the dialog and the order is left as it was.
 */
export function OrderCommands({
  organizationId,
  order,
  canConfirm,
  canManage,
  unpricedLines = [],
}: {
  organizationId: string;
  order: { id: string; orderNo: string; status: SOStatus };
  canConfirm: boolean;
  canManage: boolean;
  /** Line numbers without a price: the order cannot be confirmed until each has one. */
  unpricedLines?: number[];
}) {
  const command = useSalesOrderCommand(organizationId, order.id);
  const allowed = salesOrderCommands(order.status).filter((name) =>
    name === "confirm" ? canConfirm : canManage,
  );
  if (allowed.length === 0) return null;

  return (
    <div className="flex gap-2">
      {allowed.map((name: SalesOrderCommand) => {
        const meta = SALES_ORDER_COMMAND[name];
        if (name === "confirm" && unpricedLines.length > 0) {
          return (
            <Button key={name} size="sm" disabled title="Set a price on every line first">
              {meta.label}
            </Button>
          );
        }
        return (
          <ConfirmDialog
            key={name}
            title={meta.title}
            confirmLabel={meta.verb}
            destructive={meta.destructive}
            trigger={
              <Button size="sm" variant={name === "confirm" ? "default" : "outline"}>
                {meta.label}
              </Button>
            }
            onConfirm={async () => {
              await command.mutateAsync(name);
              toast.success(`${order.orderNo} ${meta.done}`);
            }}
          >
            {meta.consequence}
          </ConfirmDialog>
        );
      })}
    </div>
  );
}

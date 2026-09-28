"use client"; // a click with a confirmation

import { Trash2Icon } from "lucide-react";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { useDeleteConversion } from "../mutations";
import type { ConversionRow } from "../mappers";

/** Remove one conversion, after saying what stops working. */
export function DeleteConversionButton({
  productId,
  conversion,
}: {
  productId: string;
  conversion: ConversionRow;
}) {
  const remove = useDeleteConversion(productId);
  return (
    <ConfirmDialog
      trigger={
        <Button size="icon-sm" variant="ghost" aria-label={`Remove 1 ${conversion.from} = ${conversion.to}`}>
          <Trash2Icon />
        </Button>
      }
      title={`Remove the ${conversion.from} → ${conversion.to} conversion?`}
      confirmLabel="Remove conversion"
      destructive
      onConfirm={() => remove.mutateAsync(conversion.id)}
    >
      <p>
        New lines for this product can no longer be entered in {conversion.from}. Documents already saved keep
        their quantities.
      </p>
    </ConfirmDialog>
  );
}

"use client"; // receipt actions trigger interactive reversal confirmation

import { RotateCcwIcon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { useReverseGoodsReceipt } from "../mutations";

export function ReverseReceiptButton({
  organizationId,
  receiptId,
  grnNo,
}: {
  organizationId: string;
  receiptId: string;
  grnNo: string;
}) {
  const reverse = useReverseGoodsReceipt(organizationId, receiptId);

  return (
    <ConfirmDialog
      title={`Reverse receipt ${grnNo}?`}
      confirmLabel="Reverse receipt"
      destructive
      trigger={
        <Button size="sm" variant="outline" className="text-destructive hover:text-destructive">
          <RotateCcwIcon data-icon="inline-start" />
          Reverse
        </Button>
      }
      onConfirm={async () => {
        await reverse.mutateAsync({
          occurredAt: new Date().toISOString(),
        });
        toast.success("Goods receipt reversed");
      }}
    >
      Are you sure you want to reverse this goods receipt? Reversing will remove the received quantities from
      inventory.
    </ConfirmDialog>
  );
}

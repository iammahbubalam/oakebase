"use client"; // reversal asks for the business date, confirms, then runs a mutation

import { RotateCcwIcon } from "lucide-react";
import { useState } from "react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { useReverseGoodsReceipt } from "../mutations";

/**
 * Reverse a goods receipt. A reversal is a document of its own with a business time (`occurredAt`,
 * rule 9): it defaults to now in the organization's timezone and the user may set when it really
 * happened. Whether a receipt that was already invoiced can be reversed is the backend's call; its
 * refusal is shown in the dialog.
 */
export function ReverseReceiptButton({
  organizationId,
  receiptId,
  grnNo,
  timeZone,
}: {
  organizationId: string;
  receiptId: string;
  grnNo: string;
  timeZone: string | null;
}) {
  const reverse = useReverseGoodsReceipt(organizationId, receiptId);
  // What the box shows when the dialog is opened; the moment actually sent is taken at the press unless the person typed one (M-5).
  const [shown] = useState(() => nowLocalInput(timeZone));
  const [typed, setTyped] = useState<string | null>(null);
  const occurredAt = typed ?? shown;
  const inputId = `reverse-${receiptId}-at`;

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
          occurredAt: fromLocalInput(typed ?? nowLocalInput(timeZone), timeZone ?? "UTC"),
        });
        toast.success("Goods receipt reversed");
      }}
    >
      <p>
        Reversing removes the received quantities from stock again. It cannot be undone — a wrong reversal is
        corrected with a new receipt.
      </p>
      <div className="mt-3 grid gap-1.5">
        <label htmlFor={inputId} className="text-sm font-medium text-foreground">
          When did it happen?
        </label>
        <Input
          id={inputId}
          type="datetime-local"
          value={occurredAt}
          onChange={(event) => setTyped(event.target.value)}
        />
      </div>
    </ConfirmDialog>
  );
}

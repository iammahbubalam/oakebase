"use client"; // asks for the business date, confirms, then runs a mutation

import { RotateCcwIcon } from "lucide-react";
import { useState } from "react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { useReverseDelivery } from "../mutations";

/**
 * Reverse a delivery. A reversal is a document of its own with a business time (`occurredAt`, rule 9): it
 * defaults to now in the organization's timezone and the user may set when it really happened. A delivery
 * that was already invoiced is refused by the backend; the refusal is shown in the dialog.
 */
export function ReverseDeliveryButton({
  organizationId,
  deliveryId,
  deliveryNo,
  timeZone,
}: {
  organizationId: string;
  deliveryId: string;
  deliveryNo: string;
  timeZone: string | null;
}) {
  const reverse = useReverseDelivery(organizationId, deliveryId);
  // What the box shows when the dialog is opened; the moment actually sent is taken at the press unless the person typed one (M-5).
  const [shown] = useState(() => nowLocalInput(timeZone));
  const [typed, setTyped] = useState<string | null>(null);
  const occurredAt = typed ?? shown;
  const inputId = `reverse-${deliveryId}-at`;

  return (
    <ConfirmDialog
      title={`Reverse delivery ${deliveryNo}?`}
      confirmLabel="Reverse delivery"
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
        toast.success(`${deliveryNo} reversed`);
      }}
    >
      <p>
        Reversing puts the goods back in stock and the order&apos;s delivered quantities fall back. It cannot
        be undone — a wrong reversal is corrected with a new delivery.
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

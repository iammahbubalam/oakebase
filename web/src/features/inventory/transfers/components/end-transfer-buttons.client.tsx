"use client"; // confirm, then run the command

import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { useEndTransfer } from "../mutations";

/** Refuse a request (the sending place) or withdraw it (the asking place). Only while nothing was sent. */
export function EndTransferButtons({
  organizationId,
  transferId,
  transferNo,
  canReject,
  canCancel,
}: {
  organizationId: string;
  transferId: string;
  transferNo: string;
  canReject: boolean;
  canCancel: boolean;
}) {
  const end = useEndTransfer(organizationId, transferId);
  return (
    <>
      {canReject && (
        <ConfirmDialog
          title={`Refuse ${transferNo}?`}
          confirmLabel="Refuse request"
          destructive
          trigger={
            <Button size="sm" variant="outline" className="text-destructive hover:text-destructive">
              Refuse
            </Button>
          }
          onConfirm={async () => {
            await end.mutateAsync("reject");
            toast.success(`${transferNo} refused`);
          }}
        >
          <p>The request ends and nothing is sent. The place that asked can make a new request.</p>
        </ConfirmDialog>
      )}
      {canCancel && (
        <ConfirmDialog
          title={`Withdraw ${transferNo}?`}
          confirmLabel="Withdraw request"
          destructive
          trigger={
            <Button size="sm" variant="outline">
              Withdraw
            </Button>
          }
          onConfirm={async () => {
            await end.mutateAsync("cancel");
            toast.success(`${transferNo} withdrawn`);
          }}
        >
          <p>The request ends before anything was sent.</p>
        </ConfirmDialog>
      )}
    </>
  );
}

"use client"; // batch action buttons trigger block/activate status changes and creation dialogs

import { BanIcon, CheckCircle2Icon, PlusIcon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { BatchRow } from "../mappers";
import { useSetBatchStatus } from "../mutations";
import { BatchForm } from "./batch-form.client";

export function AddBatchButton({ organizationId, productId }: { organizationId: string; productId: string }) {
  return (
    <FormDialog
      title="New batch"
      trigger={
        <Button size="sm" variant="outline">
          <PlusIcon data-icon="inline-start" />
          Add batch
        </Button>
      }
    >
      {(close) => <BatchForm organizationId={organizationId} productId={productId} onDone={close} />}
    </FormDialog>
  );
}

export function ToggleBatchStatusButton({
  organizationId,
  productId,
  batch,
}: {
  organizationId: string;
  productId: string;
  batch: BatchRow;
}) {
  const setStatus = useSetBatchStatus(organizationId, productId, batch.id);
  const isBlocked = batch.status === "BLOCKED";

  if (isBlocked) {
    return (
      <Button
        size="sm"
        variant="ghost"
        className="h-7 text-xs"
        disabled={setStatus.isPending}
        onClick={async () => {
          await setStatus.mutateAsync("activate");
          toast.success(`Batch ${batch.batchNo} activated`);
        }}
      >
        <CheckCircle2Icon className="size-3.5" data-icon="inline-start" />
        Activate
      </Button>
    );
  }

  return (
    <ConfirmDialog
      title={`Block batch ${batch.batchNo}?`}
      confirmLabel="Block batch"
      trigger={
        <Button size="sm" variant="ghost" className="h-7 text-xs text-muted-foreground hover:text-foreground">
          <BanIcon className="size-3.5" data-icon="inline-start" />
          Block
        </Button>
      }
      onConfirm={async () => {
        await setStatus.mutateAsync("block");
        toast.success(`Batch ${batch.batchNo} blocked`);
      }}
    >
      Blocking this batch prevents it from being transferred or sold. Existing inventory in this batch can
      still be written off or adjusted.
    </ConfirmDialog>
  );
}

"use client"; // interaction action buttons trigger interactive logging dialogs and deletion confirmations

import { PencilIcon, PlusIcon, Trash2Icon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { CustomerInteractionRow } from "../mappers";
import { useDeleteCustomerInteraction } from "../mutations";
import { InteractionForm } from "./interaction-form.client";

export function LogInteractionButton({
  organizationId,
  customerId,
  timeZone,
}: {
  organizationId: string;
  customerId: string;
  timeZone: string | null;
}) {
  return (
    <FormDialog
      title="Log interaction"
      trigger={
        <Button size="sm" variant="outline">
          <PlusIcon data-icon="inline-start" />
          Log interaction
        </Button>
      }
    >
      {(close) => (
        <InteractionForm
          organizationId={organizationId}
          customerId={customerId}
          timeZone={timeZone}
          onDone={close}
        />
      )}
    </FormDialog>
  );
}

export function InteractionActions({
  organizationId,
  customerId,
  timeZone,
  interaction,
}: {
  organizationId: string;
  customerId: string;
  timeZone: string | null;
  interaction: CustomerInteractionRow;
}) {
  const deleteInteraction = useDeleteCustomerInteraction(organizationId, customerId);

  return (
    <div className="flex shrink-0 items-center gap-1">
      <FormDialog
        title="Edit interaction"
        trigger={
          <Button size="sm" variant="ghost" aria-label="Edit interaction">
            <PencilIcon className="size-4" />
          </Button>
        }
      >
        {(close) => (
          <InteractionForm
            organizationId={organizationId}
            customerId={customerId}
            timeZone={timeZone}
            initial={interaction}
            onDone={close}
          />
        )}
      </FormDialog>
      <ConfirmDialog
        title="Delete interaction?"
        destructive
        confirmLabel="Delete interaction"
        trigger={
          <Button
            size="sm"
            variant="ghost"
            className="text-destructive hover:text-destructive"
            aria-label="Delete interaction"
          >
            <Trash2Icon className="size-4" />
          </Button>
        }
        onConfirm={async () => {
          await deleteInteraction.mutateAsync(interaction.id);
          toast.success("Interaction deleted");
        }}
      >
        Are you sure you want to delete this interaction? This action cannot be undone.
      </ConfirmDialog>
    </div>
  );
}

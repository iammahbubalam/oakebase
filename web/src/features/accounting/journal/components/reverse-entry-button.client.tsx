"use client"; // dialog with a dated form

import { zodResolver } from "@hookform/resolvers/zod";
import { Undo2Icon } from "lucide-react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { nowLocalInput } from "@/domain/datetime";
import { useReverseJournalEntry } from "../mutations";
import { REVERSE_ERROR_FIELDS, reverseFormSchema, type ReverseFormValues } from "../schemas";

function ReverseForm({
  organizationId,
  timeZone,
  entry,
  onDone,
}: {
  organizationId: string;
  timeZone: string | null;
  entry: { id: string; entryNo: string };
  onDone: () => void;
}) {
  const form = useForm<ReverseFormValues>({
    resolver: zodResolver(reverseFormSchema),
    defaultValues: { occurredAt: nowLocalInput(timeZone) },
  });
  const reverse = useReverseJournalEntry(organizationId, entry.id, timeZone);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: reverse.mutateAsync,
    fields: ["occurredAt"],
    errorFields: REVERSE_ERROR_FIELDS,
    onSuccess: (mirror) => {
      toast.success(`${mirror.entryNo} posted, reversing ${entry.entryNo}`);
      onDone();
    },
  });
  const { errors } = form.formState;
  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />
      <p className="text-sm text-muted-foreground">
        A mirror entry is posted with every debit and credit swapped. The original stays; entries are never
        edited or deleted. An entry that was already reversed cannot be reversed again.
      </p>
      <FormField label="Date of the reversal" required error={errors.occurredAt?.message}>
        {(field) => <Input {...field} type="datetime-local" autoFocus {...form.register("occurredAt")} />}
      </FormField>
      <FormActions submitLabel="Reverse entry" pending={reverse.isPending} onCancel={onDone} />
    </form>
  );
}

export function ReverseEntryButton({
  organizationId,
  timeZone,
  entry,
}: {
  organizationId: string;
  timeZone: string | null;
  entry: { id: string; entryNo: string };
}) {
  return (
    <FormDialog
      trigger={
        <Button size="sm" variant="outline">
          <Undo2Icon data-icon="inline-start" />
          Reverse
        </Button>
      }
      title={`Reverse ${entry.entryNo}?`}
    >
      {(close) => (
        <ReverseForm organizationId={organizationId} timeZone={timeZone} entry={entry} onDone={close} />
      )}
    </FormDialog>
  );
}

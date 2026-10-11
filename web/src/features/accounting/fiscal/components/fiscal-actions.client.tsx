"use client"; // create-year dialog and period commands

import { PlusIcon } from "lucide-react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormActions } from "@/components/patterns/form-actions";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { useCreateFiscalYear, useSetPeriodStatus } from "../mutations";
import {
  FISCAL_YEAR_ERROR_FIELDS,
  FISCAL_YEAR_FORM_FIELDS,
  fiscalYearFormSchema,
  type FiscalYearFormValues,
} from "../schemas";

function FiscalYearForm({
  organizationId,
  suggestedStart,
  onDone,
}: {
  organizationId: string;
  suggestedStart: string;
  onDone: () => void;
}) {
  const form = useForm<FiscalYearFormValues>({
    resolver: zodResolver(fiscalYearFormSchema),
    defaultValues: { startsOn: suggestedStart },
  });
  const create = useCreateFiscalYear(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: FISCAL_YEAR_FORM_FIELDS,
    errorFields: FISCAL_YEAR_ERROR_FIELDS,
    onSuccess: (year) => {
      toast.success(`${year.label} created`);
      onDone();
    },
  });
  const { errors } = form.formState;
  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />
      <FormField
        label="First day"
        required
        description="The year runs twelve months from this day, in monthly periods."
        error={errors.startsOn?.message}
      >
        {(field) => <Input {...field} type="date" autoFocus {...form.register("startsOn")} />}
      </FormField>
      <FormActions submitLabel="Create year" pending={create.isPending} onCancel={onDone} />
    </form>
  );
}

export function NewFiscalYearButton({
  organizationId,
  suggestedStart,
}: {
  organizationId: string;
  suggestedStart: string;
}) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New fiscal year
        </Button>
      }
      title="New fiscal year"
      description="Posting needs a fiscal period that covers the date. Years may not overlap."
    >
      {(close) => (
        <FiscalYearForm organizationId={organizationId} suggestedStart={suggestedStart} onDone={close} />
      )}
    </FormDialog>
  );
}

/** Close an open period (stops postings dated in it) or reopen a closed one. A refusal is shown in the dialog. */
export function PeriodActions({
  organizationId,
  period,
}: {
  organizationId: string;
  period: { id: string; periodNo: number; status: "OPEN" | "CLOSED" };
}) {
  const status = useSetPeriodStatus(organizationId, period.id);
  const closing = period.status === "OPEN";
  return (
    <ConfirmDialog
      title={closing ? `Close period ${period.periodNo}?` : `Reopen period ${period.periodNo}?`}
      confirmLabel={closing ? "Close period" : "Reopen period"}
      destructive={closing}
      trigger={
        <Button size="xs" variant="ghost">
          {closing ? "Close" : "Reopen"}
        </Button>
      }
      onConfirm={async () => {
        await status.mutateAsync(closing ? "close" : "reopen");
        toast.success(closing ? `Period ${period.periodNo} closed` : `Period ${period.periodNo} reopened`);
      }}
    >
      {closing
        ? "Nothing dated in this period can be posted until it is reopened: invoices, receipts, deliveries and journal entries are refused with a clear message."
        : "Postings dated in this period are allowed again."}
    </ConfirmDialog>
  );
}

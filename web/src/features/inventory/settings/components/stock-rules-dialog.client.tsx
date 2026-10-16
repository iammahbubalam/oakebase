"use client"; // dialog: reads the rules when it opens, then edits them

import { zodResolver } from "@hookform/resolvers/zod";
import { SlidersHorizontalIcon } from "lucide-react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FormActions } from "@/components/patterns/form-actions";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { FormError } from "@/components/patterns/form-error";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import type { StockRulesValue } from "../mappers";
import { useUpdateStockRules } from "../mutations";
import { useStockRules } from "../queries";
import { STOCK_RULES_FORM_FIELDS, stockRulesFormSchema, type StockRulesFormValues } from "../schemas";

export function StockRulesButton({
  organizationId,
  place,
}: {
  organizationId: string;
  place: { id: string; code: string; name: string };
}) {
  return (
    <FormDialog
      trigger={
        <Button size="xs" variant="ghost" aria-label={`Stock rules for ${place.code}`}>
          <SlidersHorizontalIcon data-icon="inline-start" />
          Stock rules
        </Button>
      }
      title={`Stock rules: ${place.name}`}
      description="How stock behaves at this place."
    >
      {(close) => <StockRulesPanel organizationId={organizationId} placeId={place.id} onDone={close} />}
    </FormDialog>
  );
}

function StockRulesPanel({
  organizationId,
  placeId,
  onDone,
}: {
  organizationId: string;
  placeId: string;
  onDone: () => void;
}) {
  const rules = useStockRules(organizationId, placeId);
  if (rules.isPending) return <Skeleton className="h-24 w-full" aria-label="Loading the stock rules" />;
  if (rules.isError) return <ErrorState error={rules.error} onRetry={() => void rules.refetch()} />;
  return (
    <StockRulesForm organizationId={organizationId} placeId={placeId} rules={rules.data} onDone={onDone} />
  );
}

function StockRulesForm({
  organizationId,
  placeId,
  rules,
  onDone,
}: {
  organizationId: string;
  placeId: string;
  rules: StockRulesValue;
  onDone: () => void;
}) {
  const form = useForm<StockRulesFormValues>({
    resolver: zodResolver(stockRulesFormSchema),
    defaultValues: { allowNegativeStock: rules.allowNegativeStock },
  });
  const update = useUpdateStockRules(organizationId, { id: placeId, version: rules.version });
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: update.mutateAsync,
    fields: STOCK_RULES_FORM_FIELDS,
    onSuccess: () => {
      toast.success("Stock rules saved");
      onDone();
    },
  });

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && <StaleBanner what="these rules" actionLabel="Close and read them again" onAction={onDone} />}
      <FormError error={formError} messages={messages} />
      <CheckboxField
        label="Allow negative stock"
        hint="Stock here may go below zero — goods can leave before they are booked in. Turn it on only where counting lags behind selling."
        {...form.register("allowNegativeStock")}
      />
      <FormActions submitLabel="Save" pending={update.isPending} onCancel={onDone} />
    </form>
  );
}

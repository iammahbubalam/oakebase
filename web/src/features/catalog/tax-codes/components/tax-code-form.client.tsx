"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { taxCodesKeys } from "../keys";
import type { TaxCodeRow } from "../mappers";
import { useCreateTaxCode, useUpdateTaxCode } from "../mutations";
import {
  TAX_CODE_ERROR_FIELDS,
  TAX_CODE_FORM_FIELDS,
  taxCodeFormSchema,
  type TaxCodeFormValues,
} from "../schemas";

const EMPTY: TaxCodeRow = {
  id: "",
  code: "",
  name: "",
  rate: "0",
  priceInclusive: false,
  status: "ACTIVE",
  version: 0,
  inputAccountId: null,
  outputAccountId: null,
};

/** Create a tax code, or edit its name, rate and inclusivity. Lives in a FormDialog. */
export function TaxCodeForm({
  organizationId,
  taxCode,
  onDone,
}: {
  organizationId: string;
  taxCode?: TaxCodeRow;
  onDone: () => void;
}) {
  const queryClient = useQueryClient();
  const form = useForm<TaxCodeFormValues>({
    resolver: zodResolver(taxCodeFormSchema),
    defaultValues: {
      code: taxCode?.code ?? "",
      name: taxCode?.name ?? "",
      rate: taxCode ? taxCode.rate.replace(/\.?0+$/, "") || "0" : "",
      priceInclusive: taxCode?.priceInclusive ?? false,
    },
  });
  const create = useCreateTaxCode(organizationId);
  const update = useUpdateTaxCode(organizationId, taxCode ?? EMPTY);
  const mutation = taxCode ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: TAX_CODE_FORM_FIELDS,
    errorFields: TAX_CODE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(taxCode ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this tax code"
          actionLabel="Close and show the latest"
          onAction={async () => {
            await queryClient.invalidateQueries({ queryKey: taxCodesKeys.all() });
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      {taxCode ? (
        <FixedCode code={taxCode.code} />
      ) : (
        <FormField label="Code" required description="E.g. VAT15." error={errors.code?.message}>
          {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
        </FormField>
      )}
      <FormField label="Name" required error={errors.name?.message}>
        {(field) => <Input {...field} autoFocus={Boolean(taxCode)} {...form.register("name")} />}
      </FormField>
      <FormField label="Rate (%)" required description="From 0 to 100." error={errors.rate?.message}>
        {(field) => <Input {...field} inputMode="decimal" className="w-32" {...form.register("rate")} />}
      </FormField>
      <CheckboxField
        label="Prices include this tax"
        hint="Leave off if prices are quoted before tax."
        {...form.register("priceInclusive")}
      />
      <FormActions
        submitLabel={taxCode ? "Save" : "Create tax code"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

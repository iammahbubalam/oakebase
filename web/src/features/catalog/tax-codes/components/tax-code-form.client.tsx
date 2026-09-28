"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { isApiError } from "@/data/api/errors";
import { applyBackendFieldErrors } from "@/data/api/field-errors";
import { taxCodesKeys } from "../keys";
import type { TaxCodeRow } from "../mappers";
import { useCreateTaxCode, useUpdateTaxCode } from "../mutations";
import { TAX_CODE_ERROR_FIELDS, taxCodeFormSchema, type TaxCodeFormValues } from "../schemas";

const FIELDS = ["code", "name", "rate", "priceInclusive"] as const;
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
  const [error, setError] = useState<unknown>(null);
  const [stale, setStale] = useState(false);
  const { errors } = form.formState;

  async function onSubmit(values: TaxCodeFormValues) {
    setError(null);
    try {
      const saved = await mutation.mutateAsync(values);
      toast.success(taxCode ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    } catch (e) {
      if (!isApiError(e)) return setError(e);
      if (e.category === "stale") return setStale(true);
      const known = TAX_CODE_ERROR_FIELDS[e.code];
      if (known) {
        form.setError(known.field, { type: "server", message: known.message }, { shouldFocus: true });
        return;
      }
      if (e.hasFieldErrors && applyBackendFieldErrors(form.setError, e.details, FIELDS).length === 0) return;
      setError(e.toSnapshot());
    }
  }

  return (
    <form onSubmit={form.handleSubmit(onSubmit)} noValidate className="grid gap-4">
      {stale && (
        <div
          role="alert"
          className="rounded-lg bg-status-warning px-3 py-2 text-sm text-status-warning-foreground"
        >
          <p>Someone else changed this tax code meanwhile. Your changes are still below.</p>
          <Button
            type="button"
            size="sm"
            variant="outline"
            className="mt-2"
            onClick={async () => {
              await queryClient.invalidateQueries({ queryKey: taxCodesKeys.all() });
              onDone();
            }}
          >
            Close and show the latest
          </Button>
        </div>
      )}
      <FormError error={error} />
      {taxCode ? (
        <p className="text-sm">
          Code <span className="font-mono">{taxCode.code}</span>
        </p>
      ) : (
        <FormField label="Code" required description="E.g. VAT15." error={errors.code?.message}>
          {(field) => (
            <Input
              {...field}
              className="font-mono uppercase"
              autoFocus
              autoComplete="off"
              {...form.register("code")}
            />
          )}
        </FormField>
      )}
      <FormField label="Name" required error={errors.name?.message}>
        {(field) => <Input {...field} autoFocus={Boolean(taxCode)} {...form.register("name")} />}
      </FormField>
      <FormField label="Rate (%)" required description="From 0 to 100." error={errors.rate?.message}>
        {(field) => <Input {...field} inputMode="decimal" className="w-32" {...form.register("rate")} />}
      </FormField>
      <div className="flex items-start gap-2">
        <Checkbox id="priceInclusive" className="mt-0.5" {...form.register("priceInclusive")} />
        <label htmlFor="priceInclusive" className="text-sm">
          <span className="font-medium">Prices include this tax</span>
          <span className="block text-xs text-muted-foreground">
            Leave off if prices are quoted before tax.
          </span>
        </label>
      </div>
      <div className="flex justify-end gap-2">
        <Button type="button" variant="outline" onClick={onDone}>
          Cancel
        </Button>
        <Button type="submit" disabled={mutation.isPending} aria-busy={mutation.isPending}>
          {taxCode ? "Save" : "Create tax code"}
        </Button>
      </div>
    </form>
  );
}

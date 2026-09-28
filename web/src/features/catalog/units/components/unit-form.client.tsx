"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { isApiError } from "@/data/api/errors";
import { applyBackendFieldErrors } from "@/data/api/field-errors";
import { unitsKeys } from "../keys";
import type { UnitRow } from "../mappers";
import { useCreateUnit, useUpdateUnit } from "../mutations";
import { UNIT_ERROR_FIELDS, unitFormSchema, type UnitFormValues } from "../schemas";

const FIELDS = ["code", "name"] as const;

/** Create a unit, or rename one (the code never changes). Lives in a FormDialog. */
export function UnitForm({
  organizationId,
  unit,
  onDone,
}: {
  organizationId: string;
  unit?: UnitRow;
  onDone: () => void;
}) {
  const queryClient = useQueryClient();
  const form = useForm<UnitFormValues>({
    resolver: zodResolver(unitFormSchema),
    defaultValues: { code: unit?.code ?? "", name: unit?.name ?? "" },
  });
  const create = useCreateUnit(organizationId);
  const update = useUpdateUnit(organizationId, unit ?? { id: "", version: 0 });
  const mutation = unit ? update : create;
  const [error, setError] = useState<unknown>(null);
  const [stale, setStale] = useState(false);
  const { errors } = form.formState;

  async function onSubmit(values: UnitFormValues) {
    setError(null);
    try {
      const saved = await mutation.mutateAsync(values);
      toast.success(unit ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    } catch (e) {
      if (!isApiError(e)) return setError(e);
      if (e.category === "stale") return setStale(true);
      const known = UNIT_ERROR_FIELDS[e.code];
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
          <p>Someone else changed this unit meanwhile. Your text is still below.</p>
          <Button
            type="button"
            size="sm"
            variant="outline"
            className="mt-2"
            onClick={async () => {
              await queryClient.invalidateQueries({ queryKey: unitsKeys.all() });
              onDone();
            }}
          >
            Close and show the latest
          </Button>
        </div>
      )}
      <FormError error={error} />
      {unit ? (
        <p className="text-sm">
          Code <span className="font-mono">{unit.code}</span>
          <span className="block text-xs text-muted-foreground">
            A code cannot change: products and documents use it.
          </span>
        </p>
      ) : (
        <FormField
          label="Code"
          required
          description="Shared by every organization, e.g. PCS, KG, CRATE."
          error={errors.code?.message}
        >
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
        {(field) => <Input {...field} autoFocus={Boolean(unit)} {...form.register("name")} />}
      </FormField>
      <div className="flex justify-end gap-2">
        <Button type="button" variant="outline" onClick={onDone}>
          Cancel
        </Button>
        <Button type="submit" disabled={mutation.isPending} aria-busy={mutation.isPending}>
          {unit ? "Save" : "Create unit"}
        </Button>
      </div>
    </form>
  );
}

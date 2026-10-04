"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { unitsKeys } from "../keys";
import type { UnitRow } from "../mappers";
import { useCreateUnit, useUpdateUnit } from "../mutations";
import { UNIT_ERROR_FIELDS, UNIT_FORM_FIELDS, unitFormSchema, type UnitFormValues } from "../schemas";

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
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: UNIT_FORM_FIELDS,
    errorFields: UNIT_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(unit ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this unit"
          actionLabel="Close and show the latest"
          onAction={async () => {
            await queryClient.invalidateQueries({ queryKey: unitsKeys.all() });
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      {unit ? (
        <FixedCode code={unit.code} note="A code cannot change: products and documents use it." />
      ) : (
        <FormField
          label="Code"
          required
          description="Shared by every organization, e.g. PCS, KG, CRATE."
          error={errors.code?.message}
        >
          {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
        </FormField>
      )}
      <FormField label="Name" required error={errors.name?.message}>
        {(field) => <Input {...field} autoFocus={Boolean(unit)} {...form.register("name")} />}
      </FormField>
      <FormActions
        submitLabel={unit ? "Save" : "Create unit"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

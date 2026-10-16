"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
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
import { capabilityOptions } from "../../capabilities";
import type { LocationTypeRow } from "../mappers";
import { useCreateLocationType, useUpdateLocationType } from "../mutations";
import {
  LOCATION_TYPE_ERROR_FIELDS,
  LOCATION_TYPE_FORM_FIELDS,
  locationTypeFormDefaults,
  locationTypeFormSchema,
  locationTypeToFormValues,
  newLocationTypeFormSchema,
  type LocationTypeFormValues,
} from "../schemas";

/** Create one of the company's own location types, or change one. A new place of the type starts with its switches. */
export function LocationTypeForm({
  organizationId,
  type,
  onDone,
}: {
  organizationId: string;
  /** Given: change this type. Missing: create one. */
  type?: LocationTypeRow;
  onDone: () => void;
}) {
  const router = useRouter();
  const editing = type !== undefined;
  const form = useForm<LocationTypeFormValues>({
    resolver: zodResolver(editing ? locationTypeFormSchema : newLocationTypeFormSchema()),
    defaultValues: editing ? locationTypeToFormValues(type) : locationTypeFormDefaults(),
  });
  const create = useCreateLocationType(organizationId);
  const update = useUpdateLocationType(organizationId, type ?? { id: "", version: 0 });
  const mutation = editing ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: LOCATION_TYPE_FORM_FIELDS,
    errorFields: LOCATION_TYPE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(editing ? `${saved.name} saved` : `${saved.name} created`);
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this type"
          actionLabel="Close and show the latest"
          onAction={() => {
            router.refresh();
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      <div className="grid gap-4 sm:grid-cols-2">
        {editing ? (
          <FixedCode code={type.code} note="Never changes." />
        ) : (
          <FormField label="Code" required description="Short, in capitals." error={errors.code?.message}>
            {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
          </FormField>
        )}
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} autoFocus={editing} {...form.register("name")} />}
        </FormField>
      </div>
      <fieldset className="grid gap-3">
        <legend className="mb-1 text-sm font-medium">New places of this type start able to</legend>
        {capabilityOptions(type?.capabilities).map((option) => (
          <CheckboxField
            key={option.code}
            label={option.label}
            hint={option.hint}
            value={option.code}
            {...form.register("capabilities")}
          />
        ))}
        <p className="text-xs text-muted-foreground">
          Only a starting point: each place keeps its own switches, and changing a type does not change places
          that already have it.
        </p>
      </fieldset>
      <FormActions
        submitLabel={editing ? "Save" : "Create type"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

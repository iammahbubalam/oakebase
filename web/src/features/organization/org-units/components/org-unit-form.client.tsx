"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useMemo } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { LocationOptions } from "@/components/patterns/location-options";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { useCreateOrgUnit, useUpdateOrgUnit } from "../mutations";
import {
  KIND_SUGGESTIONS,
  ORG_UNIT_ERROR_FIELDS,
  ORG_UNIT_FORM_FIELDS,
  newOrgUnitFormSchema,
  orgUnitFormDefaults,
  orgUnitFormSchema,
  orgUnitToFormValues,
  type OrgUnitFormValues,
} from "../schemas";
import type { ManagedOrgUnit, OrgUnitFormContext } from "../screen";

/** Create an org unit, or rename / re-kind / move one. The code never changes. Lives in a FormDialog. */
export function OrgUnitForm({
  context,
  unit,
  defaultParentId = "",
  onDone,
}: {
  context: OrgUnitFormContext;
  /** Given: change this unit. Missing: create one. */
  unit?: ManagedOrgUnit;
  /** For "Add a unit inside this one". */
  defaultParentId?: string;
  onDone: () => void;
}) {
  const router = useRouter();
  const editing = unit !== undefined;
  const form = useForm<OrgUnitFormValues>({
    resolver: zodResolver(editing ? orgUnitFormSchema : newOrgUnitFormSchema()),
    defaultValues: editing ? orgUnitToFormValues(unit) : orgUnitFormDefaults(defaultParentId),
  });
  const create = useCreateOrgUnit(context.organizationId);
  const update = useUpdateOrgUnit(context.organizationId, unit ?? { id: "", version: 0 });
  const mutation = editing ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: ORG_UNIT_FORM_FIELDS,
    errorFields: ORG_UNIT_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(editing ? `${saved.name} saved` : `${saved.name} created`);
      onDone();
    },
  });
  const { errors } = form.formState;
  // Not itself, nor anything inside it: that would be a loop (`ORG_UNIT.PARENT_LOOP`).
  const parents = useMemo(() => {
    const excluded = new Set<string>(unit ? [unit.id, ...unit.descendantIds] : []);
    return context.parents.filter((p) => !excluded.has(p.id));
  }, [context.parents, unit]);

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this unit"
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
          <FixedCode code={unit.code} note="Never changes." />
        ) : (
          <FormField label="Code" required description="Short, in capitals." error={errors.code?.message}>
            {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
          </FormField>
        )}
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} autoFocus={editing} {...form.register("name")} />}
        </FormField>
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <FormField
          label="Kind"
          required
          description="Your own word for this level: Region, Area, Branch…"
          error={errors.kind?.message}
        >
          {(field) => <Input {...field} list="org-unit-kinds" {...form.register("kind")} />}
        </FormField>
        <FormField
          label="Inside"
          description="The unit it belongs to."
          error={errors.parentOrgUnitId?.message}
        >
          {(field) => (
            <Select {...field} {...form.register("parentOrgUnitId")}>
              {(context.canTopLevel || !unit?.parentOrgUnitId) && <option value="">— Top level —</option>}
              <LocationOptions choices={parents} />
            </Select>
          )}
        </FormField>
      </div>
      <datalist id="org-unit-kinds">
        {KIND_SUGGESTIONS.map((kind) => (
          <option key={kind} value={kind} />
        ))}
      </datalist>
      <FormActions
        submitLabel={editing ? "Save" : "Create org unit"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

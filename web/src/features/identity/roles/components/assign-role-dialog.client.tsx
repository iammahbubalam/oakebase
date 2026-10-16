"use client"; // assign role dialog manages local input state, scope dynamic selection, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { LocationOptions, type LocationChoice } from "@/components/patterns/location-options";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { useAssignRole } from "../mutations";
import {
  ASSIGN_ROLE_ERROR_FIELDS,
  ASSIGN_ROLE_FORM_FIELDS,
  assignRoleDefaults,
  assignRoleSchema,
  type AssignRoleFormValues,
} from "../schemas";

export interface AssignRoleFormProps {
  organizationId: string;
  accountId: string;
  roles: { id: string; code: string; name: string }[];
  /** Org units the role can be held over, in tree order (depth indents). */
  orgUnits: LocationChoice[];
  /** May the whole organization be chosen (`ROLE_ASSIGN` at the organization). */
  canOrganization: boolean;
  /** Locations the role can be held at, in tree order. */
  locations: LocationChoice[];
  onDone?: () => void;
}

export function AssignRoleForm({
  organizationId,
  accountId,
  roles,
  orgUnits,
  canOrganization,
  locations,
  onDone,
}: AssignRoleFormProps) {
  // Only the kinds of scope this person may grant at; the first of them is where the form starts.
  const firstScopeType = canOrganization ? "ORGANIZATION" : orgUnits.length > 0 ? "ORG_UNIT" : "LOCATION";
  const form = useForm<AssignRoleFormValues>({
    resolver: zodResolver(assignRoleSchema),
    defaultValues: {
      ...assignRoleDefaults(organizationId),
      scopeType: firstScopeType,
      scopeId: firstScopeType === "ORGANIZATION" ? organizationId : "",
    },
  });

  const assign = useAssignRole(organizationId, accountId);

  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: assign.mutateAsync,
    fields: ASSIGN_ROLE_FORM_FIELDS,
    errorFields: ASSIGN_ROLE_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Role assigned");
      onDone?.();
    },
  });

  const scopeType = useWatch({ control: form.control, name: "scopeType" });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />

      <FormField label="Role" required error={errors.roleId?.message}>
        {(field) => (
          <Select {...field} autoFocus {...form.register("roleId")}>
            <option value="">Select a role…</option>
            {roles.map((r) => (
              <option key={r.id} value={r.id}>
                {r.name} ({r.code})
              </option>
            ))}
          </Select>
        )}
      </FormField>

      <FormField label="Scope type" required error={errors.scopeType?.message}>
        {(field) => (
          <Select
            {...field}
            {...form.register("scopeType", {
              onChange: (e) => {
                const type = e.target.value;
                if (type === "ORGANIZATION") {
                  form.setValue("scopeId", organizationId);
                } else {
                  form.setValue("scopeId", "");
                }
              },
            })}
          >
            {canOrganization && <option value="ORGANIZATION">Organization (everything)</option>}
            {orgUnits.length > 0 && (
              <option value="ORG_UNIT">Org unit (that unit and everything under it)</option>
            )}
            {locations.length > 0 && (
              <option value="LOCATION">Location (that place and everything inside it)</option>
            )}
          </Select>
        )}
      </FormField>

      {scopeType === "ORG_UNIT" && (
        <FormField label="Target org unit" required error={errors.scopeId?.message}>
          {(field) => (
            <Select {...field} {...form.register("scopeId")}>
              <option value="">Select an org unit…</option>
              <LocationOptions choices={orgUnits} />
            </Select>
          )}
        </FormField>
      )}

      {scopeType === "LOCATION" && (
        <FormField label="Target location" required error={errors.scopeId?.message}>
          {(field) => (
            <Select {...field} {...form.register("scopeId")}>
              <option value="">Select a location…</option>
              <LocationOptions choices={locations} />
            </Select>
          )}
        </FormField>
      )}

      <FormActions submitLabel="Assign role" pending={assign.isPending} onCancel={onDone} />
    </form>
  );
}

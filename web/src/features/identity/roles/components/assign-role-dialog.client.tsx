"use client"; // assign role dialog manages local input state, scope dynamic selection, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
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
  branches: { id: string; code: string; name: string }[];
  warehouses: { id: string; code: string; name: string }[];
  onDone?: () => void;
}

export function AssignRoleForm({
  organizationId,
  accountId,
  roles,
  branches,
  warehouses,
  onDone,
}: AssignRoleFormProps) {
  const form = useForm<AssignRoleFormValues>({
    resolver: zodResolver(assignRoleSchema),
    defaultValues: assignRoleDefaults(organizationId),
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
                } else if (type === "BRANCH") {
                  form.setValue("scopeId", branches[0]?.id ?? "");
                } else if (type === "WAREHOUSE") {
                  form.setValue("scopeId", warehouses[0]?.id ?? "");
                }
              },
            })}
          >
            <option value="ORGANIZATION">Organization (All branches & warehouses)</option>
            <option value="BRANCH">Branch (Specific branch only)</option>
            <option value="WAREHOUSE">Warehouse (Specific warehouse only)</option>
          </Select>
        )}
      </FormField>

      {scopeType === "BRANCH" && (
        <FormField label="Target branch" required error={errors.scopeId?.message}>
          {(field) => (
            <Select {...field} {...form.register("scopeId")}>
              <option value="">Select a branch…</option>
              {branches.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.name} ({b.code})
                </option>
              ))}
            </Select>
          )}
        </FormField>
      )}

      {scopeType === "WAREHOUSE" && (
        <FormField label="Target warehouse" required error={errors.scopeId?.message}>
          {(field) => (
            <Select {...field} {...form.register("scopeId")}>
              <option value="">Select a warehouse…</option>
              {warehouses.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name} ({w.code})
                </option>
              ))}
            </Select>
          )}
        </FormField>
      )}

      <FormActions submitLabel="Assign role" pending={assign.isPending} onCancel={onDone} />
    </form>
  );
}

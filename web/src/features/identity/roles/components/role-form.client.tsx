"use client"; // role form manages local input state, permission picking, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { Controller, useForm } from "react-hook-form";
import { toast } from "sonner";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { PageHeader } from "@/components/patterns/page-header";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { rolesKeys } from "../keys";
import type { RoleDetail } from "../mappers";
import { useCreateRole, useUpdateRole } from "../mutations";
import {
  ROLE_ERROR_FIELDS,
  ROLE_FORM_FIELDS,
  roleFormDefaults,
  roleFormSchema,
  type RoleFormValues,
} from "../schemas";
import { PermissionPicker } from "./permission-picker.client";

export interface RoleFormProps {
  organizationId: string;
  orgSlug: string;
  initial?: RoleDetail | null;
  /** What this person may put in a role; `null` = everything (super admin). */
  grantable?: ReadonlySet<string> | null;
}

export function RoleForm({ organizationId, orgSlug, initial, grantable = null }: RoleFormProps) {
  const router = useRouter();
  const queryClient = useQueryClient();
  const form = useForm<RoleFormValues>({
    resolver: zodResolver(roleFormSchema),
    defaultValues: roleFormDefaults(initial),
  });

  const create = useCreateRole(organizationId);
  const update = useUpdateRole(organizationId, initial ?? { id: "", version: 0 });
  const mutation = initial ? update : create;

  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: ROLE_FORM_FIELDS,
    errorFields: ROLE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(initial ? "Role saved" : "Role created");
      const targetId = (saved as { id?: string })?.id ?? initial?.id;
      if (targetId) {
        router.push(orgPath(orgSlug, `/users/roles/${targetId}`));
      } else {
        router.push(orgPath(orgSlug, "/users/roles"));
      }
    },
  });
  const { errors } = form.formState;

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={initial ? `Edit ${initial.name}` : "New role"}
        description={
          initial
            ? `Editing permissions and details for role ${initial.code}.`
            : "Define a custom role with specific permissions."
        }
      />

      <form onSubmit={onSubmit} noValidate className="space-y-6">
        {stale && (
          <StaleBanner
            what="this role"
            actionLabel="Show the latest"
            onAction={async () => {
              if (initial) {
                await queryClient.invalidateQueries({
                  queryKey: rolesKeys.detail(organizationId, initial.id),
                });
              }
              router.refresh();
            }}
          />
        )}
        <FormError error={formError} messages={messages} />

        <div className="grid gap-4 rounded-lg border border-border bg-card p-6 shadow-xs">
          <h2 className="text-base font-semibold text-foreground">Role identity</h2>

          <FormField label="Role code" required error={errors.code?.message}>
            {(field) =>
              initial ? (
                <FixedCode code={initial.code} />
              ) : (
                <CodeInput {...field} autoFocus {...form.register("code")} />
              )
            }
          </FormField>

          <FormField label="Role name" required error={errors.name?.message}>
            {(field) => (
              <Input
                {...field}
                autoFocus={Boolean(initial)}
                placeholder="e.g. Cashier, Storekeeper, Sales Manager"
                {...form.register("name")}
              />
            )}
          </FormField>

          <FormField label="Description" error={errors.description?.message}>
            {(field) => (
              <Textarea
                {...field}
                rows={2}
                placeholder="Briefly describe what duties this role covers…"
                {...form.register("description")}
              />
            )}
          </FormField>
        </div>

        <div className="rounded-lg border border-border bg-card p-6 shadow-xs">
          <Controller
            control={form.control}
            name="permissions"
            render={({ field }) => (
              <PermissionPicker
                value={field.value}
                onChange={field.onChange}
                error={errors.permissions?.message}
                disabled={mutation.isPending}
                grantable={grantable}
              />
            )}
          />
        </div>

        <FormActions
          submitLabel={initial ? "Save changes" : "Create role"}
          pending={mutation.isPending}
          cancelHref={
            initial ? orgPath(orgSlug, `/users/roles/${initial.id}`) : orgPath(orgSlug, "/users/roles")
          }
        />
      </form>
    </div>
  );
}

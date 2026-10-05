"use client"; // user form manages local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { useCreateUser } from "../mutations";
import {
  CREATE_USER_FORM_FIELDS,
  USER_ERROR_FIELDS,
  createUserDefaults,
  createUserSchema,
  type CreateUserFormValues,
} from "../schemas";

export function UserForm({ organizationId, orgSlug }: { organizationId: string; orgSlug: string }) {
  const router = useRouter();
  const form = useForm<CreateUserFormValues>({
    resolver: zodResolver(createUserSchema),
    defaultValues: createUserDefaults(),
  });
  const create = useCreateUser(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: CREATE_USER_FORM_FIELDS,
    errorFields: USER_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("User created");
      router.push(orgPath(orgSlug, "/users"));
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-lg gap-4">
      <FormError error={formError} messages={messages} />
      <FormField label="Username" required error={errors.username?.message}>
        {(field) => <Input {...field} autoFocus {...form.register("username")} />}
      </FormField>
      <FormField label="Display name" required error={errors.displayName?.message}>
        {(field) => <Input {...field} {...form.register("displayName")} />}
      </FormField>
      <FormField label="Password" required error={errors.password?.message}>
        {(field) => (
          <Input {...field} type="password" autoComplete="new-password" {...form.register("password")} />
        )}
      </FormField>
      <FormActions
        align="start"
        submitLabel="Create user"
        pending={create.isPending}
        cancelHref={orgPath(orgSlug, "/users")}
      />
    </form>
  );
}

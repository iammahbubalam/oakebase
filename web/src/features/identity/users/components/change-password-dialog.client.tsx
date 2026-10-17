"use client"; // password dialog manages local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { useChangeUserPassword } from "../mutations";
import {
  CHANGE_PASSWORD_ERROR_FIELDS,
  CHANGE_PASSWORD_FORM_FIELDS,
  changePasswordSchema,
  type ChangePasswordFormValues,
} from "../schemas";

function PasswordForm({
  organizationId,
  userId,
  onDone,
}: {
  organizationId: string;
  userId: string;
  onDone: () => void;
}) {
  const form = useForm<ChangePasswordFormValues>({
    resolver: zodResolver(changePasswordSchema),
    defaultValues: { password: "" },
  });
  const mutation = useChangeUserPassword(organizationId, userId);
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: CHANGE_PASSWORD_FORM_FIELDS,
    errorFields: CHANGE_PASSWORD_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Password changed");
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />
      <FormField label="New password" required error={errors.password?.message}>
        {(field) => (
          <Input
            {...field}
            type="password"
            autoComplete="new-password"
            autoFocus
            {...form.register("password")}
          />
        )}
      </FormField>
      <FormActions submitLabel="Change password" pending={mutation.isPending} onCancel={onDone} />
    </form>
  );
}

export function ChangePasswordDialog({
  organizationId,
  userId,
  trigger,
}: {
  organizationId: string;
  userId: string;
  trigger: React.ReactElement;
}) {
  return (
    <FormDialog trigger={trigger} title="Reset password">
      {(close) => <PasswordForm organizationId={organizationId} userId={userId} onDone={close} />}
    </FormDialog>
  );
}

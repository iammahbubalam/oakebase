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
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { categoriesKeys } from "../keys";
import type { CategoryRow } from "../mappers";
import { useCreateCategory, useUpdateCategory } from "../mutations";
import {
  CATEGORY_ERROR_FIELDS,
  CATEGORY_FORM_FIELDS,
  categoryFormSchema,
  type CategoryFormValues,
} from "../schemas";

/** Create a category, or rename one (the code never changes). Lives in a FormDialog. */
export function CategoryForm({
  organizationId,
  category,
  onDone,
}: {
  organizationId: string;
  category?: CategoryRow;
  onDone: () => void;
}) {
  const queryClient = useQueryClient();
  const form = useForm<CategoryFormValues>({
    resolver: zodResolver(categoryFormSchema),
    defaultValues: {
      code: category?.code ?? "",
      name: category?.name ?? "",
      description: category?.description ?? "",
    },
  });
  const create = useCreateCategory(organizationId);
  const update = useUpdateCategory(organizationId, category ?? { id: "", version: 0 });
  const mutation = category ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: CATEGORY_FORM_FIELDS,
    errorFields: CATEGORY_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(category ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this category"
          actionLabel="Close and show the latest"
          onAction={async () => {
            await queryClient.invalidateQueries({ queryKey: categoriesKeys.all(organizationId) });
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      {category ? (
        <FixedCode code={category.code} note="A code cannot change: products refer to it." />
      ) : (
        <FormField label="Code" required description="Letters, digits, - and _." error={errors.code?.message}>
          {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
        </FormField>
      )}
      <FormField label="Name" required error={errors.name?.message}>
        {(field) => <Input {...field} autoFocus={Boolean(category)} {...form.register("name")} />}
      </FormField>
      <FormField label="Description" error={errors.description?.message}>
        {(field) => <Textarea {...field} rows={2} {...form.register("description")} />}
      </FormField>
      <FormActions
        submitLabel={category ? "Save" : "Create category"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

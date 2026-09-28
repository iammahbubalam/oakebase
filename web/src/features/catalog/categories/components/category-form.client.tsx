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
import { Textarea } from "@/components/ui/textarea";
import { isApiError } from "@/data/api/errors";
import { applyBackendFieldErrors } from "@/data/api/field-errors";
import { categoriesKeys } from "../keys";
import type { CategoryRow } from "../mappers";
import { useCreateCategory, useUpdateCategory } from "../mutations";
import { CATEGORY_ERROR_FIELDS, categoryFormSchema, type CategoryFormValues } from "../schemas";

const FIELDS = ["code", "name", "description"] as const;

/** Create a category, or rename an existing one (the code never changes). Lives in a FormDialog. */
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
  const [error, setError] = useState<unknown>(null);
  const [stale, setStale] = useState(false);
  const { errors } = form.formState;

  async function onSubmit(values: CategoryFormValues) {
    setError(null);
    try {
      const saved = await mutation.mutateAsync(values);
      toast.success(category ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    } catch (e) {
      if (!isApiError(e)) return setError(e);
      if (e.category === "stale") return setStale(true);
      const known = CATEGORY_ERROR_FIELDS[e.code];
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
          <p>Someone else changed this category meanwhile. Your text is still below.</p>
          <Button
            type="button"
            size="sm"
            variant="outline"
            className="mt-2"
            onClick={async () => {
              await queryClient.invalidateQueries({ queryKey: categoriesKeys.all(organizationId) });
              onDone();
            }}
          >
            Close and show the latest
          </Button>
        </div>
      )}
      <FormError error={error} />
      {category ? (
        <p className="text-sm">
          Code <span className="font-mono">{category.code}</span>
          <span className="block text-xs text-muted-foreground">
            A code cannot change: products refer to it.
          </span>
        </p>
      ) : (
        <FormField label="Code" required description="Letters, digits, - and _." error={errors.code?.message}>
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
        {(field) => <Input {...field} autoFocus={Boolean(category)} {...form.register("name")} />}
      </FormField>
      <FormField label="Description" error={errors.description?.message}>
        {(field) => <Textarea {...field} rows={2} {...form.register("description")} />}
      </FormField>
      <div className="flex justify-end gap-2">
        <Button type="button" variant="outline" onClick={onDone}>
          Cancel
        </Button>
        <Button type="submit" disabled={mutation.isPending} aria-busy={mutation.isPending}>
          {category ? "Save" : "Create category"}
        </Button>
      </div>
    </form>
  );
}

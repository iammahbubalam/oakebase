"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import type { BranchRow } from "../mappers";
import { useCreateBranch, useUpdateBranch } from "../mutations";
import { BRANCH_ERROR_FIELDS, BRANCH_FORM_FIELDS, branchFormSchema, type BranchFormValues } from "../schemas";

/** Create a branch or edit one (W-036). The code never changes. Lives in a FormDialog. */
export function BranchForm({
  organizationId,
  branch,
  onDone,
}: {
  organizationId: string;
  branch?: BranchRow;
  onDone: () => void;
}) {
  const router = useRouter();
  const form = useForm<BranchFormValues>({
    resolver: zodResolver(branchFormSchema),
    defaultValues: {
      code: branch?.code ?? "",
      name: branch?.name ?? "",
      phone: branch?.phone ?? "",
      email: branch?.email ?? "",
      line1: branch?.address.line1 ?? "",
      line2: branch?.address.line2 ?? "",
      city: branch?.address.city ?? "",
      district: branch?.address.district ?? "",
      postalCode: branch?.address.postalCode ?? "",
    },
  });
  const create = useCreateBranch(organizationId);
  const update = useUpdateBranch(
    organizationId,
    branch
      ? { id: branch.id, version: branch.version, country: branch.address.country ?? null }
      : { id: "", version: 0, country: null },
  );
  const mutation = branch ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: BRANCH_FORM_FIELDS,
    errorFields: BRANCH_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(branch ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this branch"
          actionLabel="Close and show the latest"
          onAction={() => {
            router.refresh();
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      <div className="grid gap-4 sm:grid-cols-[10rem_1fr]">
        {branch ? (
          <FixedCode code={branch.code} />
        ) : (
          <FormField label="Code" required error={errors.code?.message}>
            {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
          </FormField>
        )}
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} autoFocus={Boolean(branch)} {...form.register("name")} />}
        </FormField>
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <FormField label="Phone" error={errors.phone?.message}>
          {(field) => <Input {...field} type="tel" autoComplete="off" {...form.register("phone")} />}
        </FormField>
        <FormField label="Email" error={errors.email?.message}>
          {(field) => <Input {...field} type="email" autoComplete="off" {...form.register("email")} />}
        </FormField>
      </div>
      <fieldset className="grid gap-3">
        <legend className="mb-1 text-sm font-medium">Address</legend>
        <FormField label="Street" error={errors.line1?.message}>
          {(field) => <Input {...field} {...form.register("line1")} />}
        </FormField>
        <FormField label="Area / building" error={errors.line2?.message}>
          {(field) => <Input {...field} {...form.register("line2")} />}
        </FormField>
        <div className="grid gap-3 sm:grid-cols-3">
          <FormField label="City" error={errors.city?.message}>
            {(field) => <Input {...field} {...form.register("city")} />}
          </FormField>
          <FormField label="District" error={errors.district?.message}>
            {(field) => <Input {...field} {...form.register("district")} />}
          </FormField>
          <FormField label="Postal code" error={errors.postalCode?.message}>
            {(field) => <Input {...field} inputMode="numeric" {...form.register("postalCode")} />}
          </FormField>
        </div>
      </fieldset>
      <FormActions
        submitLabel={branch ? "Save" : "Create branch"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

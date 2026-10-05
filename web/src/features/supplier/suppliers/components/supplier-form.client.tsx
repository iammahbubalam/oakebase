"use client"; // supplier form manages local input state, tabbed sections, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { PageHeader } from "@/components/patterns/page-header";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import {
  MOBILE_BANKING_PROVIDER_LABELS,
  PAYMENT_METHOD_LABELS,
  SUPPLIER_KIND_LABELS,
  type SupplierDetail,
} from "../mappers";
import { useCreateSupplier, useUpdateSupplier } from "../mutations";
import {
  SUPPLIER_ERROR_FIELDS,
  SUPPLIER_FORM_FIELDS,
  supplierFormDefaults,
  supplierFormSchema,
  type SupplierFormValues,
} from "../schemas";

export interface SupplierFormProps {
  organizationId: string;
  orgSlug: string;
  initial?: SupplierDetail | null;
  defaults?: SupplierFormValues;
}

export function SupplierForm({ organizationId, orgSlug, initial, defaults }: SupplierFormProps) {
  const router = useRouter();
  const form = useForm<SupplierFormValues>({
    resolver: zodResolver(supplierFormSchema),
    defaultValues: defaults ?? supplierFormDefaults(initial),
  });
  const create = useCreateSupplier(organizationId);
  const update = useUpdateSupplier(organizationId, initial ?? { id: "", version: 0 });
  const mutation = initial ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: SUPPLIER_FORM_FIELDS,
    errorFields: SUPPLIER_ERROR_FIELDS,
    onSuccess: (saved) => router.push(orgPath(orgSlug, `/suppliers/${saved.id}`)),
  });
  const { errors } = form.formState;

  return (
    <div className="grid max-w-4xl gap-6">
      <PageHeader title={initial ? `Edit ${initial.name}` : "New supplier"} />
      <form onSubmit={onSubmit} noValidate className="grid gap-6">
        {stale && (
          <StaleBanner what="this supplier" actionLabel="Reload" onAction={() => window.location.reload()} />
        )}
        <FormError error={formError} messages={messages} />

        <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
          <legend className="px-1 text-sm font-semibold">Identity</legend>
          {initial ? (
            <FixedCode code={initial.code} note="A code cannot change: documents quote it." />
          ) : (
            <FormField
              label="Code"
              required
              description="Letters, digits, - and _."
              error={errors.code?.message}
            >
              {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
            </FormField>
          )}
          <FormField label="Name" required error={errors.name?.message}>
            {(field) => <Input {...field} autoFocus={Boolean(initial)} {...form.register("name")} />}
          </FormField>
          <FormField label="Legal name" error={errors.legalName?.message}>
            {(field) => <Input {...field} {...form.register("legalName")} />}
          </FormField>
          <FormField label="Kind" required error={errors.supplierKind?.message}>
            {(field) => (
              <Select {...field} {...form.register("supplierKind")}>
                {Object.entries(SUPPLIER_KIND_LABELS).map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </Select>
            )}
          </FormField>
          <FormField label="Category" error={errors.category?.message}>
            {(field) => <Input {...field} {...form.register("category")} />}
          </FormField>
          <FormField label="Website" error={errors.website?.message} className="sm:col-span-2">
            {(field) => <Input {...field} type="url" placeholder="https://" {...form.register("website")} />}
          </FormField>
          <div className="sm:col-span-2">
            <CheckboxField
              label="Preferred supplier"
              hint="Designate as a preferred supplier for purchasing."
              {...form.register("preferred")}
            />
          </div>
        </fieldset>

        <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
          <legend className="px-1 text-sm font-semibold">Statutory details</legend>
          <FormField label="BIN" description="Business Identification Number." error={errors.bin?.message}>
            {(field) => <Input {...field} className="font-mono" {...form.register("bin")} />}
          </FormField>
          <FormField label="TIN" description="Taxpayer Identification Number." error={errors.tin?.message}>
            {(field) => <Input {...field} className="font-mono" {...form.register("tin")} />}
          </FormField>
          <FormField label="Trade license no" error={errors.tradeLicenseNo?.message}>
            {(field) => <Input {...field} className="font-mono" {...form.register("tradeLicenseNo")} />}
          </FormField>
          <FormField
            label="National ID"
            description="For individual suppliers."
            error={errors.nationalId?.message}
          >
            {(field) => <Input {...field} className="font-mono" {...form.register("nationalId")} />}
          </FormField>
        </fieldset>

        <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
          <legend className="px-1 text-sm font-semibold">Commercial terms</legend>
          <FormField
            label="Payment terms (days)"
            description="0 = cash on delivery."
            error={errors.paymentTermsDays?.message}
          >
            {(field) => (
              <Input {...field} inputMode="numeric" className="w-32" {...form.register("paymentTermsDays")} />
            )}
          </FormField>
          <FormField
            label="Lead time (days)"
            description="Expected delivery lead time."
            error={errors.leadTimeDays?.message}
          >
            {(field) => (
              <Input {...field} inputMode="numeric" className="w-32" {...form.register("leadTimeDays")} />
            )}
          </FormField>
        </fieldset>

        <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
          <legend className="px-1 text-sm font-semibold">Settlement</legend>
          <FormField label="Payment method" error={errors.preferredPaymentMethod?.message}>
            {(field) => (
              <Select {...field} {...form.register("preferredPaymentMethod")}>
                <option value="">None</option>
                {Object.entries(PAYMENT_METHOD_LABELS).map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </Select>
            )}
          </FormField>
          <FormField label="Bank name" error={errors.bankName?.message}>
            {(field) => <Input {...field} {...form.register("bankName")} />}
          </FormField>
          <FormField label="Bank branch" error={errors.bankBranch?.message}>
            {(field) => <Input {...field} {...form.register("bankBranch")} />}
          </FormField>
          <FormField label="Bank account number" error={errors.bankAccountNumber?.message}>
            {(field) => <Input {...field} className="font-mono" {...form.register("bankAccountNumber")} />}
          </FormField>
          <FormField label="Bank routing number" error={errors.bankRoutingNumber?.message}>
            {(field) => <Input {...field} className="font-mono" {...form.register("bankRoutingNumber")} />}
          </FormField>
          <FormField label="Mobile banking provider" error={errors.mobileBankingProvider?.message}>
            {(field) => (
              <Select {...field} {...form.register("mobileBankingProvider")}>
                <option value="">None</option>
                {Object.entries(MOBILE_BANKING_PROVIDER_LABELS).map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </Select>
            )}
          </FormField>
          <FormField label="Mobile banking number" error={errors.mobileBankingNumber?.message}>
            {(field) => (
              <Input {...field} type="tel" className="font-mono" {...form.register("mobileBankingNumber")} />
            )}
          </FormField>
        </fieldset>

        <fieldset className="grid gap-4 rounded-lg border p-4">
          <legend className="px-1 text-sm font-semibold">Notes</legend>
          <FormField label="Notes" error={errors.notes?.message}>
            {(field) => <Textarea {...field} rows={3} {...form.register("notes")} />}
          </FormField>
        </fieldset>

        <FormActions
          align="start"
          submitLabel={initial ? "Save changes" : "Create supplier"}
          pending={mutation.isPending}
          cancelHref={orgPath(orgSlug, initial ? `/suppliers/${initial.id}` : "/suppliers")}
        />
      </form>
    </div>
  );
}

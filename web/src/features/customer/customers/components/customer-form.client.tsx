"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { useCreateCustomer, useUpdateCustomer } from "../mutations";
import {
  CUSTOMER_ERROR_FIELDS,
  CUSTOMER_FORM_FIELDS,
  customerFormSchema,
  type CustomerFormValues,
} from "../schemas";
import { CUSTOMER_SOURCE, CUSTOMER_STAGE, PRICE_CATEGORY, STARTING_STAGES } from "../stage";

/** The customer being edited: what the PUT needs besides the form's values. */
export type EditedCustomer = { id: string; code: string; version: number; assignedTo: string | null };

/**
 * Create (W-040) or edit a customer. The stage is chosen only at creation; afterwards it moves
 * through the pipeline commands on the customer's page.
 */
export function CustomerForm({
  organizationId,
  orgSlug,
  currency,
  defaults,
  customer,
}: {
  organizationId: string;
  orgSlug: string;
  currency: string | null;
  defaults: CustomerFormValues;
  customer?: EditedCustomer;
}) {
  const router = useRouter();
  const form = useForm<CustomerFormValues>({
    resolver: zodResolver(customerFormSchema),
    defaultValues: defaults,
  });
  const create = useCreateCustomer(organizationId);
  const update = useUpdateCustomer(organizationId, customer ?? { id: "", version: 0, assignedTo: null });
  const mutation = customer ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: CUSTOMER_FORM_FIELDS,
    errorFields: CUSTOMER_ERROR_FIELDS,
    onSuccess: (saved) => router.push(orgPath(orgSlug, `/customers/${saved.id}`)),
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-4xl gap-6">
      {stale && (
        <StaleBanner what="this customer" actionLabel="Reload" onAction={() => window.location.reload()} />
      )}
      <FormError error={formError} messages={messages} />

      <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
        <legend className="px-1 text-sm font-semibold">Identity</legend>
        {customer ? (
          <FixedCode code={customer.code} note="A code cannot change: invoices quote it." />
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
          {(field) => <Input {...field} autoFocus={Boolean(customer)} {...form.register("name")} />}
        </FormField>
        <FormField label="Legal name" error={errors.legalName?.message}>
          {(field) => <Input {...field} {...form.register("legalName")} />}
        </FormField>
        <FormField label="BIN" description="Business Identification Number." error={errors.bin?.message}>
          {(field) => <Input {...field} className="font-mono" {...form.register("bin")} />}
        </FormField>
        <FormField
          label="Phone"
          description="Used to find them at the counter. Spaces and dashes are fine."
          error={errors.phone?.message}
        >
          {(field) => <Input {...field} type="tel" autoComplete="off" {...form.register("phone")} />}
        </FormField>
      </fieldset>

      <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
        <legend className="px-1 text-sm font-semibold">Commercial terms</legend>
        <FormField label="Price list" error={errors.priceCategory?.message}>
          {(field) => (
            <Select {...field} {...form.register("priceCategory")}>
              <option value="">None</option>
              {Object.entries(PRICE_CATEGORY).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField
          label={`Credit limit${currency ? ` (${currency})` : ""}`}
          description="Leave empty for no limit. Checked when an order is confirmed."
          error={errors.creditLimit?.message}
        >
          {(field) => <Input {...field} inputMode="decimal" {...form.register("creditLimit")} />}
        </FormField>
        <FormField
          label="Payment terms (days)"
          description="0 = cash on delivery."
          error={errors.paymentTermsDays?.message}
        >
          {(field) => (
            <Input {...field} inputMode="numeric" className="w-32" {...form.register("paymentTermsDays")} />
          )}
        </FormField>
      </fieldset>

      <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
        <legend className="px-1 text-sm font-semibold">Pipeline</legend>
        {!customer && (
          <FormField label="Starting stage" required error={errors.stage?.message}>
            {(field) => (
              <Select {...field} {...form.register("stage")}>
                {STARTING_STAGES.map((stage) => (
                  <option key={stage} value={stage}>
                    {CUSTOMER_STAGE[stage].label}
                  </option>
                ))}
              </Select>
            )}
          </FormField>
        )}
        <FormField label="Source" required error={errors.source?.message}>
          {(field) => (
            <Select {...field} {...form.register("source")}>
              {Object.entries(CUSTOMER_SOURCE).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField
          label="Segment"
          description="Your own grouping, e.g. Grocery, Hotel."
          error={errors.category?.message}
        >
          {(field) => <Input {...field} {...form.register("category")} />}
        </FormField>
        <FormField
          label="External reference"
          description="Their id in another system (online shop)."
          error={errors.externalReference?.message}
        >
          {(field) => <Input {...field} className="font-mono" {...form.register("externalReference")} />}
        </FormField>
        <FormField label="Notes" error={errors.notes?.message} className="grid gap-1.5 sm:col-span-2">
          {(field) => <Textarea {...field} rows={3} {...form.register("notes")} />}
        </FormField>
      </fieldset>

      <FormActions
        align="start"
        submitLabel={customer ? "Save changes" : "Create customer"}
        pending={mutation.isPending}
        cancelHref={orgPath(orgSlug, customer ? `/customers/${customer.id}` : "/customers")}
      />
    </form>
  );
}

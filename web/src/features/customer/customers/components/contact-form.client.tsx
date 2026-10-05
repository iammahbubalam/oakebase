"use client"; // contact forms manage local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { customersKeys } from "../keys";
import type { CustomerContactRow } from "../mappers";
import { useCreateCustomerContact, useUpdateCustomerContact } from "../mutations";
import {
  CUSTOMER_CONTACT_ERROR_FIELDS,
  CUSTOMER_CONTACT_FORM_FIELDS,
  customerContactFormDefaults,
  customerContactFormSchema,
  type CustomerContactFormValues,
} from "../schemas";

export interface ContactFormProps {
  organizationId: string;
  customerId: string;
  initial?: CustomerContactRow | null;
  onDone?: () => void;
}

export function ContactForm({ organizationId, customerId, initial, onDone }: ContactFormProps) {
  const queryClient = useQueryClient();
  const form = useForm<CustomerContactFormValues>({
    resolver: zodResolver(customerContactFormSchema),
    defaultValues: customerContactFormDefaults(initial),
  });

  const create = useCreateCustomerContact(organizationId, customerId);
  const update = useUpdateCustomerContact(organizationId, customerId, initial ?? { id: "", version: 0 });
  const mutation = initial ? update : create;

  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: CUSTOMER_CONTACT_FORM_FIELDS,
    errorFields: CUSTOMER_CONTACT_ERROR_FIELDS,
    onSuccess: () => {
      toast.success(initial ? "Contact saved" : "Contact added");
      onDone?.();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this contact"
          actionLabel="Close and show the latest"
          onAction={async () => {
            await queryClient.invalidateQueries({
              queryKey: customersKeys.contacts(organizationId, customerId),
            });
            onDone?.();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />

      <FormField label="Name" required error={errors.name?.message}>
        {(field) => <Input {...field} autoFocus {...form.register("name")} />}
      </FormField>

      <FormField label="Designation" error={errors.designation?.message}>
        {(field) => <Input {...field} {...form.register("designation")} />}
      </FormField>

      <div className="grid gap-4 sm:grid-cols-2">
        <FormField label="Phone" description="6 to 15 digits." error={errors.phone?.message}>
          {(field) => <Input {...field} type="tel" autoComplete="off" {...form.register("phone")} />}
        </FormField>

        <FormField label="Email" error={errors.email?.message}>
          {(field) => <Input {...field} type="email" {...form.register("email")} />}
        </FormField>
      </div>

      <CheckboxField
        label="Primary contact"
        hint="Designated primary point of contact for this customer."
        {...form.register("primary")}
      />

      <FormActions
        submitLabel={initial ? "Save" : "Add contact"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

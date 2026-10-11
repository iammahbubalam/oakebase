"use client"; // contact forms manage local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { ContactFields } from "@/components/patterns/party/contact-fields";
import { StaleBanner } from "@/components/patterns/stale-banner";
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

      <ContactFields form={form} owner="customer" />

      <FormActions
        submitLabel={initial ? "Save" : "Add contact"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

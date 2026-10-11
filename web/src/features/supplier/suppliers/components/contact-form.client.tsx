"use client"; // supplier contact forms manage local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { ContactFields } from "@/components/patterns/party/contact-fields";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { suppliersKeys } from "../keys";
import type { SupplierContactRow } from "../mappers";
import { useCreateSupplierContact, useUpdateSupplierContact } from "../mutations";
import {
  SUPPLIER_CONTACT_ERROR_FIELDS,
  SUPPLIER_CONTACT_FORM_FIELDS,
  supplierContactFormDefaults,
  supplierContactFormSchema,
  type SupplierContactFormValues,
} from "../schemas";

export interface ContactFormProps {
  organizationId: string;
  supplierId: string;
  initial?: SupplierContactRow | null;
  onDone?: () => void;
}

export function ContactForm({ organizationId, supplierId, initial, onDone }: ContactFormProps) {
  const queryClient = useQueryClient();
  const form = useForm<SupplierContactFormValues>({
    resolver: zodResolver(supplierContactFormSchema),
    defaultValues: supplierContactFormDefaults(initial),
  });

  const create = useCreateSupplierContact(organizationId, supplierId);
  const update = useUpdateSupplierContact(organizationId, supplierId, initial ?? { id: "", version: 0 });
  const mutation = initial ? update : create;

  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: SUPPLIER_CONTACT_FORM_FIELDS,
    errorFields: SUPPLIER_CONTACT_ERROR_FIELDS,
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
              queryKey: suppliersKeys.contacts(organizationId, supplierId),
            });
            onDone?.();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />

      <ContactFields form={form} owner="supplier" />

      <FormActions
        submitLabel={initial ? "Save" : "Add contact"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

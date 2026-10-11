"use client"; // supplier address forms manage local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { AddressFields } from "@/components/patterns/party/address-fields";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { suppliersKeys } from "../keys";
import { ADDRESS_TYPE_LABELS, type SupplierAddressRow } from "../mappers";
import { useCreateSupplierAddress, useUpdateSupplierAddress } from "../mutations";
import {
  SUPPLIER_ADDRESS_ERROR_FIELDS,
  SUPPLIER_ADDRESS_FORM_FIELDS,
  supplierAddressFormDefaults,
  supplierAddressFormSchema,
  type SupplierAddressFormValues,
} from "../schemas";

export interface AddressFormProps {
  organizationId: string;
  supplierId: string;
  initial?: SupplierAddressRow | null;
  onDone?: () => void;
}

export function AddressForm({ organizationId, supplierId, initial, onDone }: AddressFormProps) {
  const queryClient = useQueryClient();
  const form = useForm<SupplierAddressFormValues>({
    resolver: zodResolver(supplierAddressFormSchema),
    defaultValues: supplierAddressFormDefaults(initial),
  });

  const create = useCreateSupplierAddress(organizationId, supplierId);
  const update = useUpdateSupplierAddress(organizationId, supplierId, initial ?? { id: "", version: 0 });
  const mutation = initial ? update : create;

  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: SUPPLIER_ADDRESS_FORM_FIELDS,
    errorFields: SUPPLIER_ADDRESS_ERROR_FIELDS,
    onSuccess: () => {
      toast.success(initial ? "Address saved" : "Address added");
      onDone?.();
    },
  });

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this address"
          actionLabel="Close and show the latest"
          onAction={async () => {
            await queryClient.invalidateQueries({
              queryKey: suppliersKeys.addresses(organizationId, supplierId),
            });
            onDone?.();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />

      <AddressFields
        form={form}
        owner="supplier"
        typeLabels={ADDRESS_TYPE_LABELS}
        editing={Boolean(initial)}
      />

      <FormActions
        submitLabel={initial ? "Save" : "Add address"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

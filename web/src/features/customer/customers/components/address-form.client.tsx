"use client"; // address forms manage local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { Controller, useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { AddressFields } from "@/components/patterns/party/address-fields";
import { PointInput } from "@/components/patterns/point-input.client";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { customersKeys } from "../keys";
import { ADDRESS_TYPE_LABELS, type CustomerAddressRow } from "../mappers";
import { useCreateCustomerAddress, useUpdateCustomerAddress } from "../mutations";
import {
  CUSTOMER_ADDRESS_ERROR_FIELDS,
  CUSTOMER_ADDRESS_FORM_FIELDS,
  customerAddressFormDefaults,
  customerAddressFormSchema,
  type CustomerAddressFormValues,
} from "../schemas";

export interface AddressFormProps {
  organizationId: string;
  customerId: string;
  initial?: CustomerAddressRow | null;
  onDone?: () => void;
}

export function AddressForm({ organizationId, customerId, initial, onDone }: AddressFormProps) {
  const queryClient = useQueryClient();
  const form = useForm<CustomerAddressFormValues>({
    resolver: zodResolver(customerAddressFormSchema),
    defaultValues: customerAddressFormDefaults(initial),
  });

  const create = useCreateCustomerAddress(organizationId, customerId);
  const update = useUpdateCustomerAddress(organizationId, customerId, initial ?? { id: "", version: 0 });
  const mutation = initial ? update : create;

  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: CUSTOMER_ADDRESS_FORM_FIELDS,
    errorFields: CUSTOMER_ADDRESS_ERROR_FIELDS,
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
              queryKey: customersKeys.addresses(organizationId, customerId),
            });
            onDone?.();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />

      <AddressFields
        form={form}
        owner="customer"
        typeLabels={ADDRESS_TYPE_LABELS}
        editing={Boolean(initial)}
      />

      {!initial && (
        <fieldset className="grid gap-3 rounded-md border p-3">
          <legend className="px-1 text-sm font-medium">Location on the map (optional)</legend>
          <p className="text-sm text-muted-foreground">
            Where the shop or home is, for the delivery man. An address with only a location is fine.
          </p>
          <Controller
            control={form.control}
            name="point"
            render={({ field: { value, onChange } }) => (
              <PointInput
                value={value}
                onChange={onChange}
                errors={{
                  latitude: form.formState.errors.point?.latitude?.message,
                  longitude: form.formState.errors.point?.longitude?.message,
                }}
              />
            )}
          />
        </fieldset>
      )}

      <FormActions
        submitLabel={initial ? "Save" : "Add address"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

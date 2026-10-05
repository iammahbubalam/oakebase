"use client"; // address forms manage local input state, validation and submission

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
import { Select } from "@/components/ui/select";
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
  const { errors } = form.formState;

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

      <FormField label="Address type" required error={errors.addressType?.message}>
        {(field) => (
          <Select {...field} autoFocus={!initial} {...form.register("addressType")}>
            {Object.entries(ADDRESS_TYPE_LABELS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
        )}
      </FormField>

      <FormField label="Line 1" error={errors.line1?.message}>
        {(field) => <Input {...field} autoFocus={Boolean(initial)} {...form.register("line1")} />}
      </FormField>

      <FormField label="Line 2" error={errors.line2?.message}>
        {(field) => <Input {...field} {...form.register("line2")} />}
      </FormField>

      <div className="grid gap-4 sm:grid-cols-2">
        <FormField label="City" error={errors.city?.message}>
          {(field) => <Input {...field} {...form.register("city")} />}
        </FormField>
        <FormField label="District" error={errors.district?.message}>
          {(field) => <Input {...field} {...form.register("district")} />}
        </FormField>
      </div>

      <FormField label="Postal code" error={errors.postalCode?.message}>
        {(field) => <Input {...field} className="font-mono sm:w-48" {...form.register("postalCode")} />}
      </FormField>

      <CheckboxField
        label="Default address"
        hint="Used as the default address for this customer."
        {...form.register("isDefault")}
      />

      <FormActions
        submitLabel={initial ? "Save" : "Add address"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

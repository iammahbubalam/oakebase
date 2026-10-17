"use client"; // the form: a map-capable input and two commands

import { MapPinOffIcon } from "lucide-react";
import { Controller, useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { PointInput } from "@/components/patterns/point-input.client";
import { Button } from "@/components/ui/button";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { draftFromPoint } from "@/lib/geo/point-draft";
import type { CustomerAddressRow } from "../mappers";
import { useClearAddressPoint, useSetAddressPoint } from "../mutations";
import {
  ADDRESS_POINT_ERROR_FIELDS,
  ADDRESS_POINT_FORM_FIELDS,
  addressPointFormSchema,
  type AddressPointFormValues,
} from "../schemas";

/** The body of the locate dialog. Its own file so the customer page does not carry it until someone opens the dialog. */
export default function LocateAddressForm({
  organizationId,
  customerId,
  address,
  onDone,
}: {
  organizationId: string;
  customerId: string;
  address: CustomerAddressRow;
  onDone: () => void;
}) {
  const form = useForm<AddressPointFormValues>({
    resolver: zodResolver(addressPointFormSchema),
    defaultValues: { point: draftFromPoint(address.point) },
  });
  const save = useSetAddressPoint(organizationId, customerId, address);
  const clear = useClearAddressPoint(organizationId, customerId, address);
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: save.mutateAsync,
    fields: ADDRESS_POINT_FORM_FIELDS,
    errorFields: ADDRESS_POINT_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Location saved");
      onDone();
    },
  });
  const errors = form.formState.errors.point;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />
      <Controller
        control={form.control}
        name="point"
        render={({ field: { value, onChange } }) => (
          <PointInput
            value={value}
            onChange={onChange}
            allowClear={false}
            errors={{ latitude: errors?.latitude?.message, longitude: errors?.longitude?.message }}
          />
        )}
      />
      <div className="flex flex-wrap items-center justify-between gap-2">
        {address.point ? (
          <ConfirmDialog
            title="Remove the location?"
            confirmLabel="Remove location"
            destructive
            trigger={
              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="text-destructive hover:text-destructive"
              >
                <MapPinOffIcon data-icon="inline-start" />
                Remove location
              </Button>
            }
            onConfirm={async () => {
              await clear.mutateAsync();
              toast.success("Location removed");
              onDone();
            }}
          >
            The address stays; only its place on the map is taken off.
          </ConfirmDialog>
        ) : (
          <span />
        )}
        <FormActions submitLabel="Save location" pending={save.isPending} onCancel={onDone} />
      </div>
    </form>
  );
}

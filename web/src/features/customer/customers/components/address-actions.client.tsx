"use client"; // address action buttons trigger interactive dialogs and deletion confirmations

import { PencilIcon, PlusIcon, Trash2Icon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { CustomerAddressRow } from "../mappers";
import { useDeleteCustomerAddress } from "../mutations";
import { AddressForm } from "./address-form.client";
import { LocateAddress } from "./locate-address.client";

export function AddAddressButton({
  organizationId,
  customerId,
}: {
  organizationId: string;
  customerId: string;
}) {
  return (
    <FormDialog
      title="Add address"
      trigger={
        <Button size="sm" variant="outline">
          <PlusIcon data-icon="inline-start" />
          Add address
        </Button>
      }
    >
      {(close) => <AddressForm organizationId={organizationId} customerId={customerId} onDone={close} />}
    </FormDialog>
  );
}

export function AddressActions({
  organizationId,
  customerId,
  address,
  canManage = true,
  canLocate = true,
}: {
  organizationId: string;
  customerId: string;
  address: CustomerAddressRow;
  /** Edit and delete the address (`CUSTOMER.MANAGE`). */
  canManage?: boolean;
  /** Set, correct or remove its place on the map (`CUSTOMER.LOCATE`, or `CUSTOMER.MANAGE`). */
  canLocate?: boolean;
}) {
  const deleteAddress = useDeleteCustomerAddress(organizationId, customerId);

  return (
    <div className="flex shrink-0 items-center gap-1">
      {canLocate && (
        <LocateAddress organizationId={organizationId} customerId={customerId} address={address} />
      )}
      {canManage && (
        <>
          <FormDialog
            title="Edit address"
            trigger={
              <Button size="sm" variant="ghost" aria-label="Edit address">
                <PencilIcon className="size-4" />
              </Button>
            }
          >
            {(close) => (
              <AddressForm
                organizationId={organizationId}
                customerId={customerId}
                initial={address}
                onDone={close}
              />
            )}
          </FormDialog>
          <ConfirmDialog
            title="Delete address?"
            destructive
            confirmLabel="Delete address"
            trigger={
              <Button
                size="sm"
                variant="ghost"
                className="text-destructive hover:text-destructive"
                aria-label="Delete address"
              >
                <Trash2Icon className="size-4" />
              </Button>
            }
            onConfirm={async () => {
              await deleteAddress.mutateAsync(address.id);
              toast.success("Address deleted");
            }}
          >
            Are you sure you want to delete this address? This action cannot be undone.
          </ConfirmDialog>
        </>
      )}
    </div>
  );
}

"use client"; // supplier address action buttons trigger interactive dialogs and deletion confirmations

import { PencilIcon, PlusIcon, Trash2Icon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { SupplierAddressRow } from "../mappers";
import { useDeleteSupplierAddress } from "../mutations";
import { AddressForm } from "./address-form.client";

export function AddAddressButton({
  organizationId,
  supplierId,
}: {
  organizationId: string;
  supplierId: string;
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
      {(close) => <AddressForm organizationId={organizationId} supplierId={supplierId} onDone={close} />}
    </FormDialog>
  );
}

export function AddressActions({
  organizationId,
  supplierId,
  address,
}: {
  organizationId: string;
  supplierId: string;
  address: SupplierAddressRow;
}) {
  const deleteAddress = useDeleteSupplierAddress(organizationId, supplierId);

  return (
    <div className="flex shrink-0 items-center gap-1">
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
            supplierId={supplierId}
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
    </div>
  );
}

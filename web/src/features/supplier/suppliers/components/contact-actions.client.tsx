"use client"; // supplier contact action buttons trigger interactive dialogs and deletion confirmations

import { PencilIcon, PlusIcon, Trash2Icon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { SupplierContactRow } from "../mappers";
import { useDeleteSupplierContact } from "../mutations";
import { ContactForm } from "./contact-form.client";

export function AddContactButton({
  organizationId,
  supplierId,
}: {
  organizationId: string;
  supplierId: string;
}) {
  return (
    <FormDialog
      title="Add contact"
      trigger={
        <Button size="sm" variant="outline">
          <PlusIcon data-icon="inline-start" />
          Add contact
        </Button>
      }
    >
      {(close) => <ContactForm organizationId={organizationId} supplierId={supplierId} onDone={close} />}
    </FormDialog>
  );
}

export function ContactActions({
  organizationId,
  supplierId,
  contact,
}: {
  organizationId: string;
  supplierId: string;
  contact: SupplierContactRow;
}) {
  const deleteContact = useDeleteSupplierContact(organizationId, supplierId);

  return (
    <div className="flex shrink-0 items-center gap-1">
      <FormDialog
        title="Edit contact"
        trigger={
          <Button size="sm" variant="ghost" aria-label="Edit contact">
            <PencilIcon className="size-4" />
          </Button>
        }
      >
        {(close) => (
          <ContactForm
            organizationId={organizationId}
            supplierId={supplierId}
            initial={contact}
            onDone={close}
          />
        )}
      </FormDialog>
      <ConfirmDialog
        title="Delete contact?"
        destructive
        confirmLabel="Delete contact"
        trigger={
          <Button
            size="sm"
            variant="ghost"
            className="text-destructive hover:text-destructive"
            aria-label="Delete contact"
          >
            <Trash2Icon className="size-4" />
          </Button>
        }
        onConfirm={async () => {
          await deleteContact.mutateAsync(contact.id);
          toast.success("Contact deleted");
        }}
      >
        Are you sure you want to delete this contact? This action cannot be undone.
      </ConfirmDialog>
    </div>
  );
}

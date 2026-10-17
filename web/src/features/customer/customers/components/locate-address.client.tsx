"use client"; // a dialog with a map-capable form and two commands

import { MapPinIcon } from "lucide-react";
import dynamic from "next/dynamic";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { CustomerAddressRow } from "../mappers";

const LocateAddressForm = dynamic(() => import("./locate-address-form.client"), {
  loading: () => <p className="text-sm text-muted-foreground">Loading…</p>,
});

/**
 * Set, correct or remove an address's place on the map. It is its own command, separate from editing the address text, because
 * the person who does it (a delivery man, a field rep) may hold only `CUSTOMER.LOCATE`.
 */
export function LocateAddress({
  organizationId,
  customerId,
  address,
}: {
  organizationId: string;
  customerId: string;
  address: CustomerAddressRow;
}) {
  return (
    <FormDialog
      title={address.point ? "Change the location" : "Set the location"}
      trigger={
        <Button size="sm" variant="ghost" aria-label={address.point ? "Change location" : "Set location"}>
          <MapPinIcon className="size-4" />
        </Button>
      }
    >
      {(close) => (
        <LocateAddressForm
          organizationId={organizationId}
          customerId={customerId}
          address={address}
          onDone={close}
        />
      )}
    </FormDialog>
  );
}

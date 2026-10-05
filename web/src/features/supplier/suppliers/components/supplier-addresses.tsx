import { Badge } from "@/components/ui/badge";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ADDRESS_TYPE_LABELS, type SupplierAddressRow } from "../mappers";
import { AddAddressButton, AddressActions } from "./address-actions.client";

export interface SupplierAddressesProps {
  organizationId: string;
  supplierId: string;
  addresses: SupplierAddressRow[];
  canManage: boolean;
  archived: boolean;
}

export function SupplierAddresses({
  organizationId,
  supplierId,
  addresses,
  canManage,
  archived,
}: SupplierAddressesProps) {
  return (
    <Card>
      <CardHeader>
        <div className="flex items-center gap-2">
          <CardTitle>Addresses</CardTitle>
          <Badge variant="secondary">{addresses.length}</Badge>
        </div>
        {canManage && !archived && (
          <CardAction>
            <AddAddressButton organizationId={organizationId} supplierId={supplierId} />
          </CardAction>
        )}
      </CardHeader>
      <CardContent>
        {addresses.length === 0 ? (
          <p className="text-sm text-muted-foreground">No addresses recorded for this supplier.</p>
        ) : (
          <ul className="divide-y text-sm">
            {addresses.map((address) => {
              const locality = [address.address?.city, address.address?.district, address.address?.postalCode]
                .filter(Boolean)
                .join(", ");

              return (
                <li
                  key={address.id}
                  className="flex items-start justify-between gap-4 py-3 first:pt-0 last:pb-0"
                >
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Badge variant="outline">
                        {ADDRESS_TYPE_LABELS[address.addressType] ?? address.addressType}
                      </Badge>
                      {address.isDefault && <Badge variant="secondary">Default</Badge>}
                    </div>
                    <div className="text-sm">
                      {address.address?.line1 && <div>{address.address.line1}</div>}
                      {address.address?.line2 && <div>{address.address.line2}</div>}
                      {locality && <div className="text-muted-foreground">{locality}</div>}
                      {!address.address?.line1 && !address.address?.line2 && !locality && (
                        <div className="italic text-muted-foreground">No address details.</div>
                      )}
                    </div>
                  </div>
                  {canManage && !archived && (
                    <AddressActions
                      organizationId={organizationId}
                      supplierId={supplierId}
                      address={address}
                    />
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}

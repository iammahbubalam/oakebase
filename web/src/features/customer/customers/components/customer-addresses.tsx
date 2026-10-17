import { OpenInMaps } from "@/components/patterns/open-in-maps";
import { POINT_SOURCE_LABELS } from "@/lib/geo/point-draft";
import { Badge } from "@/components/ui/badge";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ADDRESS_TYPE_LABELS, type CustomerAddressRow } from "../mappers";
import { AddAddressButton, AddressActions } from "./address-actions.client";

export interface CustomerAddressesProps {
  organizationId: string;
  customerId: string;
  addresses: CustomerAddressRow[];
  canManage: boolean;
  /** May set, correct or remove the place on the map (`CUSTOMER.LOCATE`, or `CUSTOMER.MANAGE`). */
  canLocate?: boolean;
  archived: boolean;
}

export function CustomerAddresses({
  organizationId,
  customerId,
  addresses,
  canManage,
  canLocate = canManage,
  archived,
}: CustomerAddressesProps) {
  return (
    <Card>
      <CardHeader>
        <div className="flex items-center gap-2">
          <CardTitle>Addresses</CardTitle>
          <Badge variant="secondary">{addresses.length}</Badge>
        </div>
        {canManage && !archived && (
          <CardAction>
            <AddAddressButton organizationId={organizationId} customerId={customerId} />
          </CardAction>
        )}
      </CardHeader>
      <CardContent>
        {addresses.length === 0 ? (
          <p className="text-sm text-muted-foreground">No addresses recorded for this customer.</p>
        ) : (
          <ul className="divide-y text-sm">
            {addresses.map((address) => {
              const locality = [
                address.address?.city,
                address.address?.district,
                address.address?.postalCode,
                address.address?.country,
              ]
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
                    {address.point && (
                      <div className="flex flex-wrap items-center gap-2">
                        <OpenInMaps point={address.point} />
                        <span className="text-xs text-muted-foreground">
                          Location {POINT_SOURCE_LABELS[address.point.source]}
                          {address.point.accuracyMeters
                            ? `, within about ${Math.round(Number(address.point.accuracyMeters))} m`
                            : ""}
                        </span>
                      </div>
                    )}
                  </div>
                  {(canManage || canLocate) && !archived && (
                    <AddressActions
                      organizationId={organizationId}
                      customerId={customerId}
                      address={address}
                      canManage={canManage}
                      canLocate={canLocate}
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

import { MailIcon, PhoneIcon } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import type { SupplierContactRow } from "../mappers";
import { AddContactButton, ContactActions } from "./contact-actions.client";

export interface SupplierContactsProps {
  organizationId: string;
  supplierId: string;
  contacts: SupplierContactRow[];
  canManage: boolean;
  archived: boolean;
}

export function SupplierContacts({
  organizationId,
  supplierId,
  contacts,
  canManage,
  archived,
}: SupplierContactsProps) {
  return (
    <Card>
      <CardHeader>
        <div className="flex items-center gap-2">
          <CardTitle>Contacts</CardTitle>
          <Badge variant="secondary">{contacts.length}</Badge>
        </div>
        {canManage && !archived && (
          <CardAction>
            <AddContactButton organizationId={organizationId} supplierId={supplierId} />
          </CardAction>
        )}
      </CardHeader>
      <CardContent>
        {contacts.length === 0 ? (
          <p className="text-sm text-muted-foreground">No contacts recorded for this supplier.</p>
        ) : (
          <ul className="divide-y text-sm">
            {contacts.map((contact) => (
              <li
                key={contact.id}
                className="flex items-start justify-between gap-4 py-3 first:pt-0 last:pb-0"
              >
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="font-medium text-foreground">{contact.name}</span>
                    {contact.primary && <Badge variant="secondary">Primary</Badge>}
                    {contact.designation && (
                      <span className="text-xs text-muted-foreground">({contact.designation})</span>
                    )}
                  </div>
                  <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-muted-foreground">
                    {contact.phone && (
                      <a
                        href={`tel:${contact.phone}`}
                        className="inline-flex items-center gap-1 hover:text-foreground hover:underline"
                      >
                        <PhoneIcon className="size-3.5" aria-hidden />
                        <span>{contact.phone}</span>
                      </a>
                    )}
                    {contact.email && (
                      <a
                        href={`mailto:${contact.email}`}
                        className="inline-flex items-center gap-1 hover:text-foreground hover:underline"
                      >
                        <MailIcon className="size-3.5" aria-hidden />
                        <span>{contact.email}</span>
                      </a>
                    )}
                  </div>
                </div>
                {canManage && !archived && (
                  <ContactActions organizationId={organizationId} supplierId={supplierId} contact={contact} />
                )}
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}

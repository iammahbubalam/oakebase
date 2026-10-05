"use client"; // supplier actions trigger archive/activate lifecycle transitions with feedback

import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { useSetSupplierStatus } from "../mutations";

export function SupplierActions({
  organizationId,
  supplier,
}: {
  organizationId: string;
  supplier: { id: string; code: string; name: string; archived: boolean };
}) {
  const status = useSetSupplierStatus(organizationId, supplier.id);

  return (
    <div className="flex flex-wrap gap-2">
      <LifecycleButton
        label={supplier.code}
        noun="supplier"
        archived={supplier.archived}
        onArchive={() => status.mutateAsync("archive")}
        onActivate={() => status.mutateAsync("activate")}
        consequence={
          <p>
            <strong className="text-foreground">{supplier.name}</strong> can no longer be ordered from or
            edited. Their purchase orders, bills and statements stay. You can activate them again at any time.
          </p>
        }
      />
    </div>
  );
}

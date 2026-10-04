"use client"; // create/edit dialogs and archive/activate

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import type { WarehouseRow } from "../mappers";
import { useSetWarehouseStatus } from "../mutations";
import { WarehouseForm } from "./warehouse-form.client";

export function NewWarehouseButton({ organizationId }: { organizationId: string }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New warehouse
        </Button>
      }
      title="New warehouse"
      description="A place where stock is kept. Warehouses belong to the organization, not to a branch."
    >
      {(close) => <WarehouseForm organizationId={organizationId} onDone={close} />}
    </FormDialog>
  );
}

export function WarehouseActions({
  organizationId,
  warehouse,
}: {
  organizationId: string;
  warehouse: WarehouseRow;
}) {
  const status = useSetWarehouseStatus(organizationId, warehouse.id);
  const archived = warehouse.status === "ARCHIVED";
  return (
    <div className="flex justify-end gap-1">
      {!archived && (
        <FormDialog
          trigger={
            <Button size="xs" variant="ghost" aria-label={`Edit ${warehouse.code}`}>
              <PencilIcon data-icon="inline-start" />
              Edit
            </Button>
          }
          title={`Edit ${warehouse.code}`}
        >
          {(close) => <WarehouseForm organizationId={organizationId} warehouse={warehouse} onDone={close} />}
        </FormDialog>
      )}
      <LifecycleButton
        label={warehouse.code}
        noun="warehouse"
        size="xs"
        archived={archived}
        onArchive={() => status.mutateAsync("archive")}
        onActivate={() => status.mutateAsync("activate")}
        consequence={
          <p>
            <strong className="text-foreground">{warehouse.name}</strong> can no longer receive, issue or
            transfer stock. Its history stays. You can activate it again at any time.
          </p>
        }
      />
    </div>
  );
}

"use client"; // dialogs: create, change, archive/activate

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import type { LocationTypeRow } from "../mappers";
import { useSetLocationTypeStatus } from "../mutations";
import { LocationTypeForm } from "./location-type-form.client";

export function NewLocationTypeButton({ organizationId }: { organizationId: string }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New type
        </Button>
      }
      title="New location type"
      description="Your own word for a kind of place: Cold room, Depot, Kiosk…"
    >
      {(close) => <LocationTypeForm organizationId={organizationId} onDone={close} />}
    </FormDialog>
  );
}

export function EditLocationTypeButton({
  organizationId,
  type,
}: {
  organizationId: string;
  type: LocationTypeRow;
}) {
  return (
    <FormDialog
      trigger={
        <Button size="xs" variant="ghost" aria-label={`Edit ${type.code}`}>
          <PencilIcon data-icon="inline-start" />
          Edit
        </Button>
      }
      title={`Edit ${type.name}`}
    >
      {(close) => <LocationTypeForm organizationId={organizationId} type={type} onDone={close} />}
    </FormDialog>
  );
}

export function LocationTypeStatusButton({
  organizationId,
  type,
}: {
  organizationId: string;
  type: LocationTypeRow;
}) {
  const status = useSetLocationTypeStatus(organizationId, type.id);
  return (
    <LifecycleButton
      label={type.code}
      noun="type"
      size="xs"
      archived={type.status === "ARCHIVED"}
      onArchive={() => status.mutateAsync("archive")}
      onActivate={() => status.mutateAsync("activate")}
      consequence={
        <p>
          <strong className="text-foreground">{type.name}</strong> can no longer be chosen for new places.
          Places that already have it keep it.
        </p>
      }
    />
  );
}

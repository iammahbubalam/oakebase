"use client"; // dialogs: create, change, archive/activate

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import { useSetLocationStatus } from "../mutations";
import type { LocationFormContext, ManagedLocation } from "../screen";
import { LocationForm } from "./location-form.client";

export function NewLocationButton({ context }: { context: LocationFormContext }) {
  return (
    <FormDialog
      size="lg"
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New location
        </Button>
      }
      title="New location"
      description="A place where things physically are: a shop, a warehouse, a back room."
    >
      {(close) => <LocationForm context={context} onDone={close} />}
    </FormDialog>
  );
}

export function EditLocationButton({
  context,
  place,
}: {
  context: LocationFormContext;
  place: ManagedLocation;
}) {
  return (
    <FormDialog
      size="lg"
      trigger={
        <Button size="xs" variant="ghost" aria-label={`Edit ${place.code}`}>
          <PencilIcon data-icon="inline-start" />
          Edit
        </Button>
      }
      title={`Edit ${place.name}`}
      description={place.canManageStructure ? undefined : "You can change its name and contact details."}
    >
      {(close) => <LocationForm context={context} place={place} onDone={close} />}
    </FormDialog>
  );
}

export function LocationStatusButton({
  organizationId,
  place,
}: {
  organizationId: string;
  place: ManagedLocation;
}) {
  const status = useSetLocationStatus(organizationId, place.id);
  return (
    <LifecycleButton
      label={place.code}
      noun="location"
      size="xs"
      archived={place.status === "ARCHIVED"}
      onArchive={() => status.mutateAsync("archive")}
      onActivate={() => status.mutateAsync("activate")}
      consequence={
        <p>
          <strong className="text-foreground">{place.name}</strong> can no longer be chosen on new documents.
          It can only be archived when nothing depends on it — stock, open orders or transfers — and its
          sub-places are archived first; if something does, you will be told exactly what. Everything recorded
          stays.
        </p>
      }
    />
  );
}

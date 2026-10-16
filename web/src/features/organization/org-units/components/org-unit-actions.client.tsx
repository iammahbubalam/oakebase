"use client"; // dialogs: create, change, archive/activate

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import { useSetOrgUnitStatus } from "../mutations";
import type { ManagedOrgUnit, OrgUnitFormContext } from "../screen";
import { OrgUnitForm } from "./org-unit-form.client";

export function NewOrgUnitButton({ context }: { context: OrgUnitFormContext }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New org unit
        </Button>
      }
      title="New org unit"
      description="A region, area, branch or team — whoever is responsible for some places."
    >
      {(close) => <OrgUnitForm context={context} onDone={close} />}
    </FormDialog>
  );
}

/** "Add a unit inside this one" — the same form with the parent already chosen. */
export function AddInsideOrgUnitButton({
  context,
  unit,
}: {
  context: OrgUnitFormContext;
  unit: ManagedOrgUnit;
}) {
  return (
    <FormDialog
      trigger={
        <Button size="xs" variant="ghost" aria-label={`Add a unit inside ${unit.code}`}>
          <PlusIcon data-icon="inline-start" />
          Add inside
        </Button>
      }
      title={`New unit inside ${unit.name}`}
    >
      {(close) => <OrgUnitForm context={context} defaultParentId={unit.id} onDone={close} />}
    </FormDialog>
  );
}

export function EditOrgUnitButton({ context, unit }: { context: OrgUnitFormContext; unit: ManagedOrgUnit }) {
  return (
    <FormDialog
      trigger={
        <Button size="xs" variant="ghost" aria-label={`Edit ${unit.code}`}>
          <PencilIcon data-icon="inline-start" />
          Edit
        </Button>
      }
      title={`Edit ${unit.name}`}
    >
      {(close) => <OrgUnitForm context={context} unit={unit} onDone={close} />}
    </FormDialog>
  );
}

export function OrgUnitStatusButton({
  organizationId,
  unit,
}: {
  organizationId: string;
  unit: ManagedOrgUnit;
}) {
  const status = useSetOrgUnitStatus(organizationId, unit.id);
  return (
    <LifecycleButton
      label={unit.code}
      noun="org unit"
      size="xs"
      archived={unit.status === "ARCHIVED"}
      onArchive={() => status.mutateAsync("archive")}
      onActivate={() => status.mutateAsync("activate")}
      consequence={
        <p>
          <strong className="text-foreground">{unit.name}</strong> can no longer be chosen as responsible for
          places. It can only be archived when its sub-units are archived and it operates no active place; if
          not, you will be told what is in the way. Everything recorded stays.
        </p>
      }
    />
  );
}

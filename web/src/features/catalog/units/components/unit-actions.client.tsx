"use client"; // create and edit dialogs

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { UnitRow } from "../mappers";
import { UnitForm } from "./unit-form.client";

export function NewUnitButton({ organizationId }: { organizationId: string }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New unit
        </Button>
      }
      title="New unit of measure"
      description="Units are shared by every organization in this installation."
    >
      {(close) => <UnitForm organizationId={organizationId} onDone={close} />}
    </FormDialog>
  );
}

export function EditUnitButton({ organizationId, unit }: { organizationId: string; unit: UnitRow }) {
  return (
    <FormDialog
      trigger={
        <Button size="xs" variant="ghost" aria-label={`Edit ${unit.code}`}>
          <PencilIcon data-icon="inline-start" />
          Edit
        </Button>
      }
      title={`Edit ${unit.code}`}
    >
      {(close) => <UnitForm organizationId={organizationId} unit={unit} onDone={close} />}
    </FormDialog>
  );
}

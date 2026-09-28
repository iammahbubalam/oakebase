"use client"; // create and edit dialogs

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { TaxCodeRow } from "../mappers";
import { TaxCodeForm } from "./tax-code-form.client";

export function NewTaxCodeButton({ organizationId }: { organizationId: string }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New tax code
        </Button>
      }
      title="New tax code"
      description="Shared by every organization. Recorded for later — no tax is calculated on documents yet."
    >
      {(close) => <TaxCodeForm organizationId={organizationId} onDone={close} />}
    </FormDialog>
  );
}

export function EditTaxCodeButton({
  organizationId,
  taxCode,
}: {
  organizationId: string;
  taxCode: TaxCodeRow;
}) {
  return (
    <FormDialog
      trigger={
        <Button size="xs" variant="ghost" aria-label={`Edit ${taxCode.code}`}>
          <PencilIcon data-icon="inline-start" />
          Edit
        </Button>
      }
      title={`Edit ${taxCode.code}`}
    >
      {(close) => <TaxCodeForm organizationId={organizationId} taxCode={taxCode} onDone={close} />}
    </FormDialog>
  );
}

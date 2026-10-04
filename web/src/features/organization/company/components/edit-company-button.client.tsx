"use client"; // the edit dialog

import { PencilIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { Button } from "@/components/ui/button";
import type { CompanyDetails } from "../mappers";
import { CompanyForm } from "./company-form.client";

export function EditCompanyButton({ company }: { company: CompanyDetails }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PencilIcon data-icon="inline-start" />
          Edit
        </Button>
      }
      title="Company details"
      description={`The code ${company.code} and the base currency ${company.baseCurrency} do not change.`}
    >
      {(close) => <CompanyForm company={company} onDone={close} />}
    </FormDialog>
  );
}

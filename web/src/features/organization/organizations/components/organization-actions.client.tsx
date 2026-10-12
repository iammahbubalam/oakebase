"use client"; // create dialog and archive/activate

import { PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import type { OrganizationRow } from "../mappers";
import { useSetOrganizationStatus } from "../mutations";
import { OrganizationForm } from "./organization-form.client";

export function NewOrganizationButton() {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New company
        </Button>
      }
      title="New company"
      description="A separate set of books with its own branches, warehouses, users and chart of accounts."
    >
      {(close) => <OrganizationForm onDone={close} />}
    </FormDialog>
  );
}

export function OrganizationStatusButton({ organization }: { organization: OrganizationRow }) {
  const status = useSetOrganizationStatus(organization.id);
  return (
    <LifecycleButton
      label={organization.code}
      noun="company"
      size="xs"
      archived={organization.status === "ARCHIVED"}
      onArchive={() => status.mutateAsync("archive")}
      onActivate={() => status.mutateAsync("activate")}
      consequence={
        <p>
          <strong className="text-foreground">{organization.name}</strong> can no longer be worked in until it
          is activated again. Its branches and warehouses must be archived first; everything recorded stays.
        </p>
      }
    />
  );
}

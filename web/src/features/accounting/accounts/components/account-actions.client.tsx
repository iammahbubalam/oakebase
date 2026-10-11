"use client"; // create/edit dialogs and archive/activate

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import type { AccountRow } from "../mappers";
import { useSetAccountStatus } from "../mutations";
import { AccountForm } from "./account-form.client";

export function NewAccountButton({
  organizationId,
  chart,
}: {
  organizationId: string;
  chart: readonly AccountRow[];
}) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New account
        </Button>
      }
      title="New account"
      description="An account of the chart. Its code cannot be changed later."
    >
      {(close) => <AccountForm organizationId={organizationId} chart={chart} onDone={close} />}
    </FormDialog>
  );
}

export function AccountActions({
  organizationId,
  account,
  chart,
}: {
  organizationId: string;
  account: AccountRow;
  chart: readonly AccountRow[];
}) {
  const status = useSetAccountStatus(organizationId, account.id);
  const archived = account.status === "ARCHIVED";
  return (
    <div className="flex justify-end gap-1">
      {!archived && (
        <FormDialog
          trigger={
            <Button size="xs" variant="ghost" aria-label={`Edit ${account.code}`}>
              <PencilIcon data-icon="inline-start" />
              Edit
            </Button>
          }
          title={`Edit ${account.code}`}
        >
          {(close) => (
            <AccountForm organizationId={organizationId} chart={chart} account={account} onDone={close} />
          )}
        </FormDialog>
      )}
      <LifecycleButton
        label={account.code}
        noun="account"
        size="xs"
        archived={archived}
        onArchive={() => status.mutateAsync("archive")}
        onActivate={() => status.mutateAsync("activate")}
        consequence={
          <p>
            <strong className="text-foreground">
              {account.code} — {account.name}
            </strong>{" "}
            can no longer receive journal lines. Its history stays. An account that already has postings
            cannot be archived.
          </p>
        }
      />
    </div>
  );
}

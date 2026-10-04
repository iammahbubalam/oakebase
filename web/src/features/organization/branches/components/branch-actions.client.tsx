"use client"; // create/edit dialogs and archive/activate

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import type { BranchRow } from "../mappers";
import { useSetBranchStatus } from "../mutations";
import { BranchForm } from "./branch-form.client";

export function NewBranchButton({ organizationId }: { organizationId: string }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New branch
        </Button>
      }
      title="New branch"
      description="An office or shop that sells and buys."
    >
      {(close) => <BranchForm organizationId={organizationId} onDone={close} />}
    </FormDialog>
  );
}

export function BranchActions({ organizationId, branch }: { organizationId: string; branch: BranchRow }) {
  const status = useSetBranchStatus(organizationId, branch.id);
  const archived = branch.status === "ARCHIVED";
  return (
    <div className="flex justify-end gap-1">
      {!archived && (
        <FormDialog
          trigger={
            <Button size="xs" variant="ghost" aria-label={`Edit ${branch.code}`}>
              <PencilIcon data-icon="inline-start" />
              Edit
            </Button>
          }
          title={`Edit ${branch.code}`}
        >
          {(close) => <BranchForm organizationId={organizationId} branch={branch} onDone={close} />}
        </FormDialog>
      )}
      <LifecycleButton
        label={branch.code}
        noun="branch"
        size="xs"
        archived={archived}
        onArchive={() => status.mutateAsync("archive")}
        onActivate={() => status.mutateAsync("activate")}
        consequence={
          <p>
            <strong className="text-foreground">{branch.name}</strong> can no longer be used on new orders or
            purchases. Its documents stay. You can activate it again at any time.
          </p>
        }
      />
    </div>
  );
}

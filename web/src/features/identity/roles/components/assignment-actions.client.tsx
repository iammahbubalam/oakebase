"use client"; // assignment actions trigger interactive dialogs and revocation confirmations

import { PlusIcon, Trash2Icon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import type { LocationChoice } from "@/components/patterns/location-options";

import { Button } from "@/components/ui/button";
import type { AssignmentRow } from "../mappers";
import { useRevokeRoleAssignment } from "../mutations";
import { AssignRoleForm } from "./assign-role-dialog.client";

export function AssignRoleButton({
  organizationId,
  accountId,
  roles,
  orgUnits,
  canOrganization,
  locations,
}: {
  organizationId: string;
  accountId: string;
  roles: { id: string; code: string; name: string }[];
  orgUnits: LocationChoice[];
  canOrganization: boolean;
  locations: LocationChoice[];
}) {
  return (
    <FormDialog
      title="Assign role"
      trigger={
        <Button size="sm" variant="outline">
          <PlusIcon data-icon="inline-start" />
          Assign role
        </Button>
      }
    >
      {(close) => (
        <AssignRoleForm
          organizationId={organizationId}
          accountId={accountId}
          roles={roles}
          orgUnits={orgUnits}
          canOrganization={canOrganization}
          locations={locations}
          onDone={close}
        />
      )}
    </FormDialog>
  );
}

export function RevokeAssignmentButton({
  organizationId,
  accountId,
  assignment,
}: {
  organizationId: string;
  accountId: string;
  assignment: AssignmentRow;
}) {
  const revoke = useRevokeRoleAssignment(organizationId, accountId);

  return (
    <ConfirmDialog
      title={`Revoke ${assignment.roleName}?`}
      confirmLabel="Revoke role"
      destructive
      trigger={
        <Button
          size="sm"
          variant="ghost"
          className="text-destructive hover:text-destructive"
          aria-label="Revoke role"
        >
          <Trash2Icon className="size-4" />
        </Button>
      }
      onConfirm={async () => {
        await revoke.mutateAsync(assignment.id);
        toast.success("Role assignment revoked");
      }}
    >
      Are you sure you want to revoke the <strong>{assignment.roleName}</strong> role for this user at{" "}
      <strong>{assignment.scopeName}</strong>?
    </ConfirmDialog>
  );
}

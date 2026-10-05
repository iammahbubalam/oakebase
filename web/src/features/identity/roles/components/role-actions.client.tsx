"use client"; // role actions trigger archive confirmation and state transitions

import { ArchiveIcon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { useArchiveRole } from "../mutations";

export function ArchiveRoleButton({
  organizationId,
  roleId,
  roleName,
}: {
  organizationId: string;
  roleId: string;
  roleName: string;
}) {
  const archive = useArchiveRole(organizationId, roleId);

  return (
    <ConfirmDialog
      title={`Archive ${roleName}?`}
      confirmLabel="Archive role"
      destructive
      trigger={
        <Button size="sm" variant="outline" className="text-destructive hover:text-destructive">
          <ArchiveIcon data-icon="inline-start" />
          Archive
        </Button>
      }
      onConfirm={async () => {
        await archive.mutateAsync();
        toast.success("Role archived");
      }}
    >
      Are you sure you want to archive this role? Users with this role will no longer be able to perform its
      actions unless assigned another active role.
    </ConfirmDialog>
  );
}

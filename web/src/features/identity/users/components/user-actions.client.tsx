"use client"; // user actions trigger disable/enable, password changes, and session revocations

import { KeyRoundIcon } from "lucide-react";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import { useSetUserStatus } from "../mutations";
import { ChangePasswordDialog } from "./change-password-dialog.client";
import { RevokeSessionsDialog } from "./revoke-sessions-dialog.client";

export function UserActions({
  organizationId,
  user,
  canRevoke,
}: {
  organizationId: string;
  user: { id: string; username: string; displayName: string; disabled: boolean };
  canRevoke: boolean;
}) {
  const status = useSetUserStatus(organizationId, user.id);

  return (
    <div className="flex flex-wrap gap-2">
      <ChangePasswordDialog
        organizationId={organizationId}
        userId={user.id}
        trigger={
          <Button size="sm" variant="outline">
            <KeyRoundIcon data-icon="inline-start" />
            Reset password
          </Button>
        }
      />
      <LifecycleButton
        label={user.username}
        noun="user"
        archived={user.disabled}
        onArchive={() => status.mutateAsync("disable")}
        onActivate={() => status.mutateAsync("enable")}
        consequence={
          <p>
            <strong className="text-foreground">{user.displayName}</strong> will not be able to sign in until
            their account is enabled again.
          </p>
        }
      />
      {canRevoke && (
        <RevokeSessionsDialog organizationId={organizationId} accountId={user.id} username={user.username} />
      )}
    </div>
  );
}

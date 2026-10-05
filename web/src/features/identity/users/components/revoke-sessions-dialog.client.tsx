"use client"; // revoke dialog triggers interactive confirmation and session revocation

import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { useRevokeUserSessions } from "../mutations";

export function RevokeSessionsDialog({
  organizationId,
  accountId,
  username,
}: {
  organizationId: string;
  accountId: string;
  username: string;
}) {
  const revoke = useRevokeUserSessions(organizationId, accountId);

  return (
    <ConfirmDialog
      trigger={
        <Button size="sm" variant="outline">
          End sessions
        </Button>
      }
      title={`End all sessions for ${username}?`}
      confirmLabel="End sessions"
      destructive
      onConfirm={async () => {
        const res = await revoke.mutateAsync();
        toast.success(`Ended ${res.sessionsEnded} session(s)`);
      }}
    >
      <p>
        <strong className="text-foreground">{username}</strong> will be signed out on their next request. They
        can sign in again unless their account is disabled.
      </p>
    </ConfirmDialog>
  );
}

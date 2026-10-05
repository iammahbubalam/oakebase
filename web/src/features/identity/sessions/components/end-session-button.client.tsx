"use client"; // end session button triggers interactive termination confirmation

import { LogOutIcon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { useEndSession } from "../mutations";

export function EndSessionButton({ sessionId }: { sessionId: string }) {
  const endSession = useEndSession();

  return (
    <ConfirmDialog
      title="End this session?"
      confirmLabel="End session"
      destructive
      trigger={
        <Button size="sm" variant="outline" className="text-destructive hover:text-destructive">
          <LogOutIcon data-icon="inline-start" />
          End session
        </Button>
      }
      onConfirm={async () => {
        await endSession.mutateAsync(sessionId);
        toast.success("Session ended");
      }}
    >
      Are you sure you want to end this session? That device will be signed out immediately and will require a
      new sign-in to access Oakebase.
    </ConfirmDialog>
  );
}

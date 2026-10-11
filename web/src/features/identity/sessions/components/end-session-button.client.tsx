"use client"; // end session button triggers interactive termination confirmation

import { LogOutIcon } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { useRouter } from "next/navigation";
import { useEndSession } from "../mutations";

export function EndSessionButton({ sessionId, current = false }: { sessionId: string; current?: boolean }) {
  const endSession = useEndSession();
  const router = useRouter();

  return (
    <ConfirmDialog
      title={current ? "End the session you are using?" : "End this session?"}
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
        // Ending the session in use signs this browser out: leave for the sign-in page.
        if (current) router.push("/login");
      }}
    >
      {current
        ? "This is the session you are using right now. You will be signed out immediately and taken to the sign-in page."
        : "That device will be signed out immediately and will require a new sign-in to access Oakebase."}
    </ConfirmDialog>
  );
}

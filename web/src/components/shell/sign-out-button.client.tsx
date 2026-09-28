"use client"; // signing out is a click

import { LogOutIcon } from "lucide-react";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { signOut } from "@/data/api/auth";

/**
 * Revokes the session on the server, then a **full** page load to /login: every cached query and
 * in-memory state of the old session is gone, and Back cannot show it again.
 */
export function SignOutButton() {
  const [pending, setPending] = useState(false);
  return (
    <Button
      variant="ghost"
      size="sm"
      disabled={pending}
      aria-busy={pending}
      onClick={async () => {
        setPending(true);
        await signOut().catch(() => undefined); // cookies are cleared by our route even if Spring is down
        window.location.replace("/login");
      }}
    >
      <LogOutIcon data-icon="inline-start" />
      Sign out
    </Button>
  );
}

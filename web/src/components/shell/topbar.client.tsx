"use client"; // sign-out is interactive (the rest of the shell becomes server-rendered in W-023)

import { useQueryClient } from "@tanstack/react-query";
import { LogOutIcon } from "lucide-react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/button";
import { signOut } from "@/data/api/auth";

/** The top bar. `children` is the organization switcher, rendered by the layout. */
export function Topbar({ displayName, children }: { displayName: string; children?: React.ReactNode }) {
  const router = useRouter();
  const queryClient = useQueryClient();

  async function handleSignOut() {
    await signOut();
    queryClient.clear();
    router.replace("/login");
    router.refresh();
  }

  return (
    <header className="flex h-14 items-center gap-3 border-b px-4">
      <span className="font-semibold">Oakebase</span>
      {children}
      <div className="ml-auto flex items-center gap-2">
        <span className="text-sm text-muted-foreground">{displayName}</span>
        <Button variant="ghost" size="sm" onClick={handleSignOut}>
          <LogOutIcon data-icon="inline-start" />
          Sign out
        </Button>
      </div>
    </header>
  );
}

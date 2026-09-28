"use client";

import { useQueryClient } from "@tanstack/react-query";
import { LogOutIcon } from "lucide-react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/button";
import { useWorkspace } from "@/lib/session/workspace";

export function Topbar() {
  const { me, organizations, organization, setOrganizationId } = useWorkspace();
  const router = useRouter();
  const queryClient = useQueryClient();

  async function signOut() {
    await fetch("/api/auth/logout", { method: "POST" });
    queryClient.clear();
    router.replace("/login");
    router.refresh();
  }

  return (
    <header className="flex h-14 items-center gap-3 border-b px-4">
      <span className="font-semibold">Oakebase</span>
      {organizations.length > 1 ? (
        <select
          aria-label="Organization"
          className="h-8 rounded-md border bg-background px-2 text-sm"
          value={organization?.id ?? ""}
          onChange={(e) => {
            setOrganizationId(e.target.value);
            queryClient.invalidateQueries();
          }}
        >
          {organizations.map((o) => (
            <option key={o.id} value={o.id}>
              {o.name}
            </option>
          ))}
        </select>
      ) : (
        organization && <span className="text-sm text-muted-foreground">{organization.name}</span>
      )}
      <div className="ml-auto flex items-center gap-2">
        {me && <span className="text-sm text-muted-foreground">{me.displayName}</span>}
        <Button variant="ghost" size="sm" onClick={signOut}>
          <LogOutIcon data-icon="inline-start" />
          Sign out
        </Button>
      </div>
    </header>
  );
}

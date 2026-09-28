"use client"; // organization switcher and sign-out are interactive (server-rendered shell in W-023)

import { useQueryClient } from "@tanstack/react-query";
import { LogOutIcon } from "lucide-react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/button";
import { signOut } from "@/data/api/auth";
import { useWorkspace } from "@/components/layout/workspace-provider.client";

export function Topbar() {
  const { me, organizations, organization, setOrganizationId } = useWorkspace();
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
        <Button variant="ghost" size="sm" onClick={handleSignOut}>
          <LogOutIcon data-icon="inline-start" />
          Sign out
        </Button>
      </div>
    </header>
  );
}

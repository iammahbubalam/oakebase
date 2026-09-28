"use client"; // reads the client-side session context — the home page becomes fully server-rendered in W-025

import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { Card, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { NAV } from "@/components/layout/nav";
import { useWorkspace } from "@/components/layout/workspace-provider.client";

export function HomeShortcuts() {
  const { me, can } = useWorkspace();
  const modules = NAV.filter((n) => n.href !== "/" && (!n.permission || can(n.permission)));
  return (
    <>
      <PageHeader
        title={me ? `Welcome, ${me.displayName}` : "Welcome"}
        description="Pick a module to start."
      />
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {modules.map((m) => (
          <Link key={m.href} href={m.href}>
            <Card className="h-full transition-colors hover:bg-muted/50">
              <CardHeader>
                <CardTitle className="text-base">{m.label}</CardTitle>
                <CardDescription>{m.description}</CardDescription>
              </CardHeader>
            </Card>
          </Link>
        ))}
      </div>
    </>
  );
}

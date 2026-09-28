import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import type { MenuEntry } from "@/components/shell/menu";
import { Card, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { orgPath } from "@/lib/url/org-path";

/** One card per area the user may open. Server-rendered: the page decides what is visible. */
export function HomeShortcuts({
  displayName,
  orgSlug,
  entries,
}: {
  displayName: string;
  orgSlug: string;
  entries: MenuEntry[];
}) {
  return (
    <>
      <PageHeader title={`Welcome, ${displayName}`} description="Pick a module to start." />
      {entries.length === 0 && (
        <EmptyState title="No modules are available to your account yet.">
          Ask an administrator to give you access.
        </EmptyState>
      )}
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {entries.map((m) => (
          <Link key={m.href} href={orgPath(orgSlug, m.href)}>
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

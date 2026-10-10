import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import type { MenuEntry } from "@/components/shell/menu";
import { Card, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { orgPath } from "@/lib/url/org-path";
import { CompanyDetailsBanner } from "./company-details-banner";
import { DueDeliveriesCard, type DueDeliveryItem } from "./due-deliveries-card";

export type { DueDeliveryItem };

/** One card per area the user may open. Server-rendered: the page decides what is visible. */
export function HomeShortcuts({
  displayName,
  orgSlug,
  entries,
  isDefaultOrganization = false,
  dueDeliveries,
}: {
  displayName: string;
  orgSlug: string;
  entries: MenuEntry[];
  isDefaultOrganization?: boolean;
  dueDeliveries?: DueDeliveryItem[] | null;
}) {
  return (
    <div className="space-y-6">
      {isDefaultOrganization && <CompanyDetailsBanner orgSlug={orgSlug} />}

      <PageHeader title={`Welcome, ${displayName}`} description="Pick a module to start." />

      {dueDeliveries && (
        <DueDeliveriesCard orgSlug={orgSlug} deliveries={dueDeliveries} />
      )}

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
    </div>
  );
}

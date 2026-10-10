import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { Card, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { orgPath } from "@/lib/url/org-path";

export type InventoryLink = { path: string; title: string; description: string };

export function InventoryPage({ orgSlug, links }: { orgSlug: string; links: InventoryLink[] }) {
  return (
    <div className="space-y-6">
      <PageHeader
        title="Inventory"
        description="Stock on hand, movements, adjustments, and warehouse transfers."
      />
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {links.map((link) => (
          <Link key={link.path} href={orgPath(orgSlug, link.path)}>
            <Card className="h-full transition-colors hover:bg-muted/50">
              <CardHeader>
                <CardTitle className="text-base">{link.title}</CardTitle>
                <CardDescription>{link.description}</CardDescription>
              </CardHeader>
            </Card>
          </Link>
        ))}
      </div>
    </div>
  );
}

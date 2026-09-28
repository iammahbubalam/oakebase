import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { Card, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { orgPath } from "@/lib/url/org-path";

export type SetupLink = { path: string; title: string; description: string };

/** "Catalog setup": the reference lists products are built from. The page passes only what the user may open. */
export function CatalogSetupPage({ orgSlug, links }: { orgSlug: string; links: SetupLink[] }) {
  return (
    <>
      <PageHeader title="Catalog setup" description="The lists products are built from." />
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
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
    </>
  );
}

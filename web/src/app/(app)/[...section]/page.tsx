import { notFound } from "next/navigation";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { findNav } from "@/components/layout/nav";

/**
 * Placeholder for every sidebar module that has no screen yet, so navigation is complete from day
 * one. A real screen is a static route (e.g. `app/(app)/catalog/products/page.tsx`), which wins
 * over this catch-all; flip `ready: true` in `lib/nav.ts` when it lands.
 */
export default async function SectionPlaceholder({ params }: PageProps<"/[...section]">) {
  const { section } = await params;
  const item = findNav("/" + section.join("/"));
  if (!item) notFound();
  return (
    <>
      <PageHeader title={item.label} description={item.description} />
      <EmptyState title="Coming soon">
        This screen is not built yet. See <code>web/AGENTS.md</code> → “Adding a screen”.
      </EmptyState>
    </>
  );
}

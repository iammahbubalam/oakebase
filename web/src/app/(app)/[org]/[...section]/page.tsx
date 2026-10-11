import { notFound } from "next/navigation";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { findMenuEntry } from "@/features/registry";

/**
 * Placeholder for every menu entry that has no screen yet, so navigation is complete from day one.
 * A real screen is a static route (created by `pnpm new:object`), which wins over this catch-all;
 * flip `ready: true` in the area's `manifest.ts` when it lands.
 */
export default async function SectionPlaceholder({ params }: PageProps<"/[org]/[...section]">) {
  const { section } = await params;
  const item = findMenuEntry("/" + section.join("/"));
  if (!item) notFound();
  return (
    <>
      <PageHeader title={item.label} description={item.description} />
      <EmptyState title="Coming soon">
        This part of Oakebase is not available yet. It will appear here when it is ready.
      </EmptyState>
    </>
  );
}

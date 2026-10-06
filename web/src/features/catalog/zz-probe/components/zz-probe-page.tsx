import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";

/** The Zz probe screen. A Server Component: interactive parts go in *.client.tsx leaves (rule C2). */
export function ZzProbePage() {
  return (
    <>
      <PageHeader title="Zz probe" />
      <EmptyState title="Nothing here yet" />
    </>
  );
}

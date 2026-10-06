import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";

/** The Orders screen. A Server Component: interactive parts go in *.client.tsx leaves (rule C2). */
export function OrdersPage() {
  return (
    <>
      <PageHeader title="Orders" />
      <EmptyState title="Nothing here yet" />
    </>
  );
}

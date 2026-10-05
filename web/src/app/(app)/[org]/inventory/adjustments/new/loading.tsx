import { PageHeader } from "@/components/patterns/page-header";
import { Skeleton } from "@/components/ui/skeleton";

export default function Loading() {
  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <PageHeader
        title="New stock adjustment"
        description="Record inventory adjustments for recounts, wastage, opening balances, or returns."
      />
      <Skeleton className="h-96 w-full rounded-lg" />
    </div>
  );
}

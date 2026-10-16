import { PageHeader } from "@/components/patterns/page-header";
import { Skeleton } from "@/components/ui/skeleton";

export default function Loading() {
  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <PageHeader
        title="New stock transfer"
        description="Ask for stock to come to a location, or send it out."
      />
      <Skeleton className="h-96 w-full rounded-lg" />
    </div>
  );
}

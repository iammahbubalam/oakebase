import { Skeleton } from "@/components/ui/skeleton";

export default function TaxCodesLoading() {
  return (
    <div className="space-y-3" aria-busy="true" aria-label="Loading Tax codes">
      <Skeleton className="h-8 w-48" />
      <Skeleton className="h-64 w-full" />
    </div>
  );
}

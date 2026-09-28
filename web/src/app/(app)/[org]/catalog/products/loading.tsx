import { Skeleton } from "@/components/ui/skeleton";

export default function ProductsLoading() {
  return (
    <div className="space-y-4" aria-busy="true" aria-label="Loading products">
      <Skeleton className="h-8 w-40" />
      <Skeleton className="h-8 w-80" />
      <div className="space-y-1 rounded-lg border p-2">
        {Array.from({ length: 10 }, (_, i) => (
          <Skeleton key={i} className="h-9 w-full" />
        ))}
      </div>
    </div>
  );
}

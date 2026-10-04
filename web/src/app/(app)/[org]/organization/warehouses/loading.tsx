import { Skeleton } from "@/components/ui/skeleton";

export default function WarehousesLoading() {
  return (
    <div className="space-y-3" aria-busy="true" aria-label="Loading Warehouses">
      <Skeleton className="h-8 w-48" />
      <Skeleton className="h-64 w-full" />
    </div>
  );
}

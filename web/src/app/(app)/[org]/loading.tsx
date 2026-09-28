import { Skeleton } from "@/components/ui/skeleton";

/** Shown while a signed-in page renders on the server: the page's shape, so nothing jumps when it arrives. */
export default function OrganizationLoading() {
  return (
    <div className="space-y-4" aria-busy="true" aria-label="Loading">
      <Skeleton className="h-8 w-56" />
      <Skeleton className="h-4 w-80" />
      <div className="space-y-2 pt-2">
        {Array.from({ length: 8 }, (_, i) => (
          <Skeleton key={i} className="h-9 w-full" />
        ))}
      </div>
    </div>
  );
}

import { PageHeader } from "@/components/patterns/page-header";
import { Skeleton } from "@/components/ui/skeleton";

export default function Loading() {
  return (
    <>
      <PageHeader title="Stock transfers" />
      <Skeleton className="h-64 w-full rounded-lg" />
    </>
  );
}

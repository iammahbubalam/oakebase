"use client"; // Next requires error boundaries to be Client Components

import { BoundaryError } from "@/components/patterns/boundary-error.client";

export default function WarehousesError({
  error,
  retry,
}: {
  error: Error & { digest?: string };
  retry: () => void;
}) {
  return <BoundaryError error={error} onRetry={retry} />;
}

"use client"; // Next requires error boundaries to be Client Components

import { ErrorState } from "@/components/patterns/error-state.client";

export default function WarehousesError({
  error,
  retry,
}: {
  error: Error & { digest?: string };
  retry: () => void;
}) {
  return <ErrorState error={error} onRetry={retry} />;
}

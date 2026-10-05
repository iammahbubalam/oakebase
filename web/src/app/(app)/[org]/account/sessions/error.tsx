"use client"; // error boundaries are client components by Next's design

import { ErrorState } from "@/components/patterns/error-state.client";

export default function ErrorBoundary({
  error,
  reset,
}: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  return <ErrorState error={error} onRetry={reset} />;
}

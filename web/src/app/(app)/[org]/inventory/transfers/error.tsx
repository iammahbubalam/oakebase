"use client"; // error boundaries are client components by Next's design

import { BoundaryError } from "@/components/patterns/boundary-error.client";

export default function ErrorBoundary({
  error,
  retry,
}: {
  error: Error & { digest?: string };
  retry: () => void;
}) {
  return <BoundaryError error={error} onRetry={retry} />;
}

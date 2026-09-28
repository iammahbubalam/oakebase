"use client"; // Next requires error boundaries to be Client Components

import { ErrorState } from "@/components/patterns/error-state.client";

/**
 * Unexpected failures only — the backend's expected ones (unreachable, busy, not found) are handled
 * by the page through `attempt()`. Production hides a server error's message, so this shows the
 * generic description and the digest as the reference to find it in the server log.
 */
export default function OrganizationError({
  error,
  retry,
}: {
  error: Error & { digest?: string };
  retry: () => void;
}) {
  return <ErrorState error={error} onRetry={retry} reference={error.digest} />;
}

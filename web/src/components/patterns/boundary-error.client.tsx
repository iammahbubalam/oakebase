"use client"; // reports from the browser and renders the error state

import { usePathname } from "next/navigation";
import { useEffect } from "react";
import { ErrorState } from "@/components/patterns/error-state.client";
import { buildReport } from "@/lib/errors/client-report";

/** Tell our server about an unexpected error, once per error. Fire and forget: reporting must never fail a page. */
export function reportClientError(error: unknown, location: string): void {
  try {
    // A beacon survives the page being closed and cannot fail it. No fallback: reporting is best effort.
    navigator.sendBeacon?.(
      "/api/client-errors",
      new Blob([JSON.stringify(buildReport(error, location))], { type: "application/json" }),
    );
  } catch {
    // reporting is best effort
  }
}

/**
 * What every `error.tsx` renders: the error state, and a report to our own server (ADR-017) so support can join
 * it with the backend's log by correlation id or digest. Expected failures (`attempt()`) never come here.
 */
export function BoundaryError({
  error,
  onRetry,
  reference,
}: {
  error: Error & { digest?: string };
  onRetry: () => void;
  reference?: string;
}) {
  const pathname = usePathname();
  useEffect(() => {
    reportClientError(error, pathname);
  }, [error, pathname]);
  return <ErrorState error={error} onRetry={onRetry} reference={reference ?? error.digest} />;
}

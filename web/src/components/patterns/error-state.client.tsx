"use client"; // "Try again" re-renders the page and the heading takes focus — both need the browser

import { AlertCircleIcon } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef } from "react";
import { Button, buttonVariants } from "@/components/ui/button";
import { describe } from "@/lib/errors/describe";

/**
 * Every error the user sees (errors-and-recovery.md): the description from `describe()`, the one
 * recovery it names, and the reference support needs to find the log line (rule M1). Focus moves to
 * the heading so a screen reader announces it. `onRetry` defaults to re-rendering the page on the
 * server; `reference` is shown when there is no correlation id (e.g. an error boundary's digest).
 */
export function ErrorState({
  error,
  onRetry,
  reference,
}: {
  error: unknown;
  onRetry?: () => void;
  reference?: string;
}) {
  const router = useRouter();
  const heading = useRef<HTMLHeadingElement>(null);
  const described = describe(error);
  const correlationId =
    typeof error === "object" && error !== null && "correlationId" in error
      ? (error.correlationId as string | undefined)
      : undefined;
  const shownReference =
    described.showCorrelationId || !correlationId ? (correlationId ?? reference) : undefined;

  useEffect(() => heading.current?.focus(), []);

  return (
    <div
      role="alert"
      className="flex flex-col items-center gap-2 rounded-lg border border-dashed p-10 text-center"
    >
      <AlertCircleIcon className="size-6 text-destructive" aria-hidden />
      <h2 ref={heading} tabIndex={-1} className="font-medium outline-none">
        {described.title}
      </h2>
      {described.detail && <p className="max-w-md text-sm text-muted-foreground">{described.detail}</p>}
      {shownReference && (
        <p className="text-xs text-muted-foreground">
          Reference: <span className="font-mono select-all">{shownReference}</span>
        </p>
      )}
      <div className="mt-2">
        {(described.action === "retry" || described.action === "wait" || described.action === "reload") && (
          <Button variant="outline" size="sm" onClick={onRetry ?? (() => router.refresh())}>
            {described.action === "reload" ? "Reload" : "Try again"}
          </Button>
        )}
        {described.action === "sign_in" && (
          <Link href="/login" className={buttonVariants({ variant: "outline", size: "sm" })}>
            Sign in
          </Link>
        )}
        {described.action === "back" && (
          <Button variant="outline" size="sm" onClick={() => router.back()}>
            Go back
          </Button>
        )}
      </div>
    </div>
  );
}

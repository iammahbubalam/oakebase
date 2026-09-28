"use client"; // drives "load more" and announces the new rows

import { Loader2Icon } from "lucide-react";
import { Button } from "@/components/ui/button";
import { describe } from "@/lib/errors/describe";

/**
 * The footer of every cursor list (rule D9: no page numbers, no total). Shows "Load more" while the
 * backend says there is more, a spinner while loading, the error with a retry when a page fails
 * (the rows above stay — rule G4), and announces how many rows arrived to screen readers.
 */
export function LoadMoreFooter({
  noun,
  hasMore,
  isLoading,
  error,
  lastPageSize,
  onLoadMore,
}: {
  /** Plural, lower case: "products". */
  noun: string;
  hasMore: boolean;
  isLoading: boolean;
  error: unknown;
  /** Rows the last page brought — announced after a load. */
  lastPageSize: number;
  onLoadMore: () => void;
}) {
  const failure = error ? describe(error) : null;
  const visible = hasMore || failure !== null;
  return (
    <div
      className={
        visible ? "flex flex-col items-center justify-center gap-1 border-t py-3 text-sm" : "contents"
      }
    >
      <p aria-live="polite" className="sr-only">
        {isLoading ? `Loading more ${noun}` : lastPageSize > 0 ? `${lastPageSize} ${noun} loaded` : ""}
      </p>
      {failure && (
        <p role="alert" className="text-destructive">
          {failure.title}
        </p>
      )}
      {visible && (
        <Button variant="outline" size="sm" onClick={onLoadMore} disabled={isLoading} aria-busy={isLoading}>
          {isLoading && <Loader2Icon className="animate-spin" data-icon="inline-start" />}
          {failure ? "Try again" : `Load more ${noun}`}
        </Button>
      )}
    </div>
  );
}

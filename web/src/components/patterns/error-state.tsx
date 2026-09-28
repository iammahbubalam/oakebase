import { AlertCircleIcon } from "lucide-react";
import { Button } from "@/components/ui/button";
import { isApiError } from "@/data/api/errors";

/** Shows the backend's error code and correlation id — what support needs to find the log line. */
export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const api = isApiError(error) ? error : null;
  return (
    <div
      role="alert"
      className="flex flex-col items-center gap-2 rounded-lg border border-destructive/30 p-10 text-center"
    >
      <AlertCircleIcon className="size-6 text-destructive" aria-hidden />
      <p className="font-medium">{api?.message ?? "Something went wrong."}</p>
      {api && (
        <p className="font-mono text-xs text-muted-foreground">
          {api.code}
          {api.correlationId ? ` · ${api.correlationId}` : ""}
        </p>
      )}
      {onRetry && (
        <Button variant="outline" size="sm" onClick={onRetry}>
          Try again
        </Button>
      )}
    </div>
  );
}

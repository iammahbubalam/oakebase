import { AlertCircleIcon, InboxIcon } from "lucide-react";
import { Button } from "@/components/ui/button";
import { isApiError } from "@/lib/api/errors";

export function EmptyState({ title, children }: { title: string; children?: React.ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 rounded-lg border border-dashed p-10 text-center">
      <InboxIcon className="size-6 text-muted-foreground" aria-hidden />
      <p className="font-medium">{title}</p>
      {children && <div className="text-sm text-muted-foreground">{children}</div>}
    </div>
  );
}

/** Shows the backend's error code and correlation id — what support needs to find the log line. */
export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const api = isApiError(error) ? error : null;
  return (
    <div role="alert" className="flex flex-col items-center gap-2 rounded-lg border border-destructive/30 p-10 text-center">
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

export function PageHeader({ title, description, actions }: { title: string; description?: string; actions?: React.ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">{title}</h1>
        {description && <p className="text-sm text-muted-foreground">{description}</p>}
      </div>
      {actions}
    </div>
  );
}

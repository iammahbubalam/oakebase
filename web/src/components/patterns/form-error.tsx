import { AlertCircleIcon } from "lucide-react";
import { describe } from "@/lib/errors/describe";

/**
 * The form-level error area: what a save failure means (from `describe()`), any backend messages
 * that belong to no field, and the reference to quote when it is our fault. Announced with
 * `role="alert"`. Field errors go under their fields instead (FormField).
 */
export function FormError({ error, messages = [] }: { error: unknown; messages?: string[] }) {
  if (!error && messages.length === 0) return null;
  const described = error ? describe(error) : null;
  const correlationId =
    typeof error === "object" && error !== null && "correlationId" in error
      ? (error.correlationId as string | undefined)
      : undefined;
  return (
    <div
      role="alert"
      className="flex gap-2 rounded-lg border border-destructive/30 bg-status-danger px-3 py-2 text-sm text-status-danger-foreground"
    >
      <AlertCircleIcon className="mt-0.5 size-4 shrink-0" aria-hidden />
      <div className="space-y-1">
        {described && <p className="font-medium">{described.title}</p>}
        {described?.detail && <p>{described.detail}</p>}
        {messages.map((m) => (
          <p key={m}>{m}</p>
        ))}
        {described?.showCorrelationId && correlationId && (
          <p className="text-xs">
            Reference: <span className="font-mono select-all">{correlationId}</span>
          </p>
        )}
      </div>
    </div>
  );
}

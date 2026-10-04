import { Button } from "@/components/ui/button";

/**
 * "Someone else changed this record since you opened it" (412, rule E2). The user's input stays in
 * the form below; the action shows the latest version (re-applying the change is their call).
 */
export function StaleBanner({
  what,
  actionLabel = "Show the latest",
  onAction,
}: {
  /** "this category", "the company details", … */
  what: string;
  actionLabel?: string;
  onAction: () => void;
}) {
  return (
    <div
      role="alert"
      // Above the fields: bring it into view next to where the user pressed Save.
      ref={(el) => el?.scrollIntoView?.({ block: "nearest", behavior: "smooth" })}
      className="flex flex-wrap items-center gap-3 rounded-lg bg-status-warning px-3 py-2 text-sm text-status-warning-foreground"
    >
      <p className="min-w-0 flex-1">
        <strong>Someone else changed {what}</strong> since you opened it. Your changes are still below.
      </p>
      <Button type="button" size="sm" variant="outline" onClick={onAction}>
        {actionLabel}
      </Button>
    </div>
  );
}

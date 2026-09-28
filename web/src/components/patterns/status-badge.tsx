import type { StatusMeta, StatusTone } from "@/domain/status";
import { cn } from "@/lib/cn";

const TONES: Record<StatusTone, string> = {
  neutral: "bg-status-neutral text-status-neutral-foreground",
  info: "bg-status-info text-status-info-foreground",
  success: "bg-status-success text-status-success-foreground",
  warning: "bg-status-warning text-status-warning-foreground",
  danger: "bg-status-danger text-status-danger-foreground",
};

/** A status as a labelled pill: `<StatusBadge {...LIFECYCLE_STATUS[product.status]} />`. The text always carries the meaning. */
export function StatusBadge({ label, tone }: StatusMeta) {
  return (
    <span
      className={cn(
        "inline-flex h-5 items-center rounded-full px-2 text-xs font-medium whitespace-nowrap",
        TONES[tone],
      )}
    >
      {label}
    </span>
  );
}

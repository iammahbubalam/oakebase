import { formatDateTime } from "@/domain/datetime";

/** A business time (`occurredAt`) in the organization's timezone: `27 Sep 2026, 14:05` (ADR-020). */
export function DateTimeText({ instant, timeZone }: { instant: string; timeZone: string | null }) {
  return (
    <time dateTime={instant} className="tabular-nums">
      {formatDateTime(instant, timeZone)}
    </time>
  );
}

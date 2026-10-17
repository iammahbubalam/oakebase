/**
 * Business time in the organization's timezone (ADR-020, rule H8): `27 Sep 2026, 14:05`. The backend
 * sends instants (`occurredAt`, UTC); the organization has a timezone. When it is unknown (`null`,
 * backend gap Q-B11) the time is shown in UTC and says so, rather than in a guessed zone.
 */
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

const partsFormatters = new Map<string, Intl.DateTimeFormat>();

function parts(instant: Date, timeZone: string) {
  let f = partsFormatters.get(timeZone);
  if (!f) {
    f = new Intl.DateTimeFormat("en-US", {
      timeZone,
      year: "numeric",
      month: "numeric",
      day: "numeric",
      hour: "numeric",
      minute: "numeric",
      second: "numeric",
      hourCycle: "h23",
    });
    partsFormatters.set(timeZone, f);
  }
  const out: Record<string, number> = {};
  for (const p of f.formatToParts(instant)) if (p.type !== "literal") out[p.type] = Number(p.value);
  return out as { year: number; month: number; day: number; hour: number; minute: number; second: number };
}

const two = (n: number) => String(n).padStart(2, "0");

/** `2026-09-27T18:30:00Z` in `Asia/Dhaka` → `28 Sep 2026, 00:30`. */
export function formatDateTime(instant: string, timeZone: string | null): string {
  const p = parts(new Date(instant), timeZone ?? "UTC");
  const text = `${p.day} ${MONTHS[p.month - 1]} ${p.year}, ${two(p.hour)}:${two(p.minute)}`;
  return timeZone ? text : `${text} UTC`;
}

/** `2026-09-27T18:30:00Z` in `Asia/Dhaka` → `28 Sep 2026`. */
export function formatDate(instant: string, timeZone: string | null): string {
  const p = parts(new Date(instant), timeZone ?? "UTC");
  return `${p.day} ${MONTHS[p.month - 1]} ${p.year}`;
}

/** Calendar date `YYYY-MM-DD` in the organization's timezone (defaults to now). */
export function todayDateString(timeZone: string | null, date: Date = new Date()): string {
  const p = parts(date, timeZone ?? "UTC");
  return `${p.year}-${two(p.month)}-${two(p.day)}`;
}

/**
 * "Now" as the default of a business-time input: the **organization's** wall clock, because
 * `fromLocalInput` reads the typed value in that zone. (`new Date().toISOString().slice(0, 16)` is the
 * UTC wall clock — 6 hours early in Dhaka — which is how documents were once pre-dated.)
 */
export function nowLocalInput(timeZone: string | null, date: Date = new Date()): string {
  return toLocalInput(date.toISOString(), timeZone ?? "UTC");
}

/** An instant as the value of an `<input type="datetime-local">` in the organization's timezone. */
export function toLocalInput(instant: string, timeZone: string): string {
  const p = parts(new Date(instant), timeZone);
  return `${p.year}-${two(p.month)}-${two(p.day)}T${two(p.hour)}:${two(p.minute)}`;
}

/**
 * What the user typed in a `datetime-local` input, read as wall-clock time in the organization's
 * timezone → the instant to send: `2026-09-28T00:30` in `Asia/Dhaka` → `2026-09-27T18:30:00.000Z`.
 */
export function fromLocalInput(value: string, timeZone: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(value);
  if (!match) throw new RangeError(`not a date and time: "${value}"`);
  const [, y, mo, d, h, mi] = match.map(Number) as [number, number, number, number, number, number];
  const wall = Date.UTC(y, mo - 1, d, h, mi);
  // The zone's offset at that moment, refined once for a moment near a daylight-saving change.
  let guess = wall - offsetAt(wall, timeZone);
  guess = wall - offsetAt(guess, timeZone);
  return new Date(guess).toISOString();
}

function offsetAt(epochMs: number, timeZone: string): number {
  const p = parts(new Date(epochMs), timeZone);
  return Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute, p.second) - Math.floor(epochMs / 1000) * 1000;
}

/** The calendar day `days` after (or before, if negative) a calendar day: `2026-10-31` + 1 = `2026-11-01`. No time zone is involved. */
export function addDays(value: string, days: number): string {
  if (!isCalendarDate(value)) throw new RangeError(`not a calendar date: "${value}"`);
  const [year, month, day] = value.split("-").map(Number) as [number, number, number];
  return new Date(Date.UTC(year, month - 1, day + days)).toISOString().slice(0, 10);
}

/** A calendar day (`2026-10-10`) as people read it (`10 Oct 2026`). No time zone is involved: a day is a day. Anything that is not a real day is returned as it came. */
export function formatCalendarDate(value: string): string {
  if (!isCalendarDate(value)) return value;
  const [year, month, day] = value.split("-").map(Number) as [number, number, number];
  return `${day} ${MONTHS[month - 1]} ${year}`;
}

/** `YYYY-MM-DD` that is a real calendar date (`2026-02-30` is not). */
export function isCalendarDate(value: string): boolean {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!m) return false;
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const date = new Date(Date.UTC(y, mo - 1, d));
  return date.getUTCFullYear() === y && date.getUTCMonth() === mo - 1 && date.getUTCDate() === d;
}

/**
 * The first instant of a calendar day in the organization's timezone — the `from` of a date range:
 * `2026-10-01` in `Asia/Dhaka` -> `2026-09-30T18:00:00.000Z`. A missing zone reads as UTC, like the display.
 */
export function startOfDayInstant(date: string, timeZone: string | null): string {
  if (!isCalendarDate(date)) throw new RangeError(`not a calendar date: "${date}"`);
  return fromLocalInput(`${date}T00:00`, timeZone ?? "UTC");
}

/**
 * The last instant of a calendar day in the organization's timezone — the `to` of a date range. The
 * backend's `to` is inclusive (`occurred_at <= to`), so the whole chosen day is included.
 */
export function endOfDayInstant(date: string, timeZone: string | null): string {
  if (!isCalendarDate(date)) throw new RangeError(`not a calendar date: "${date}"`);
  const next = new Date(
    Date.UTC(Number(date.slice(0, 4)), Number(date.slice(5, 7)) - 1, Number(date.slice(8, 10)) + 1),
  );
  const nextDay = `${next.getUTCFullYear()}-${two(next.getUTCMonth() + 1)}-${two(next.getUTCDate())}`;
  return new Date(Date.parse(startOfDayInstant(nextDay, timeZone)) - 1).toISOString();
}

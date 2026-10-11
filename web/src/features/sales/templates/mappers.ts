import type { components } from "@/generated/schema";
import { formatQuantity } from "@/domain/quantity";

export type Template = components["schemas"]["RecurringOrderTemplateResponse"];
export type TemplateSlot = Template["slots"][number];
export type DueDelivery = components["schemas"]["DueDeliveryResponse"];

export type TemplateStatus = Template["status"];
export const TEMPLATE_STATUS: Record<
  TemplateStatus,
  { label: string; tone: "success" | "neutral" | "danger" }
> = {
  ACTIVE: { label: "Active", tone: "success" },
  PAUSED: { label: "Paused", tone: "neutral" },
  ARCHIVED: { label: "Archived", tone: "neutral" },
};

export const WEEKDAYS = [
  "Monday",
  "Tuesday",
  "Wednesday",
  "Thursday",
  "Friday",
  "Saturday",
  "Sunday",
] as const;

/** `1` → Monday … `7` → Sunday (ISO, as the backend counts). */
export function weekdayName(weekday: number | null): string {
  return weekday !== null && weekday >= 1 && weekday <= 7 ? WEEKDAYS[weekday - 1]! : "?";
}

/** When a slot happens, in words: "Every day", "Every Monday", "On the 15th of each month", "On 2026-12-25". */
export function describeWhen(
  slot: Pick<TemplateSlot, "kind" | "weekday" | "monthDay" | "onDate">,
  everyNWeeks = 1,
): string {
  switch (slot.kind) {
    case "DAILY":
      return "Every day";
    case "WEEKDAY":
      return everyNWeeks > 1
        ? `Every ${everyNWeeks} weeks on ${weekdayName(slot.weekday)}`
        : `Every ${weekdayName(slot.weekday)}`;
    case "MONTH_DAY":
      return `On day ${slot.monthDay} of each month`;
    case "DATE":
      return `On ${slot.onDate}`;
  }
}

export type SlotRow = { when: string; what: string };

/** The slots as the page lists them: when, and what is delivered ("5 L Fresh milk"). */
export function toSlotRows(template: Pick<Template, "slots" | "everyNWeeks">): SlotRow[] {
  return template.slots.map((slot) => ({
    when: describeWhen(slot, template.everyNWeeks),
    what: `${formatQuantity(slot.quantity)} ${slot.uomCode} ${slot.productName}`,
  }));
}

/**
 * The live template of a customer (there is at most one ACTIVE or PAUSED, `SALES.RECURRING_ORDER_TEMPLATE_EXISTS`),
 * and the archived ones for history, newest first.
 */
export function splitTemplates(templates: readonly Template[]): {
  live: Template | null;
  archived: Template[];
} {
  const live = templates.find((t) => t.status !== "ARCHIVED") ?? null;
  const archived = templates
    .filter((t) => t.status === "ARCHIVED")
    .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt));
  return { live, archived };
}

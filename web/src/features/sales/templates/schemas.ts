import * as z from "zod/mini";
import { optionalText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { QUANTITY_SCALE, compareDecimals, formatDecimal, parseDecimal, trimDecimal } from "@/domain/decimal";
import { isCalendarDate } from "@/domain/datetime";
import type { components } from "@/generated/schema";

type CreateRequest = components["schemas"]["CreateRecurringOrderTemplateRequest"];
type UpdateRequest = components["schemas"]["UpdateRecurringOrderTemplateRequest"];

export const SLOT_KINDS = ["DAILY", "WEEKDAY", "MONTH_DAY", "DATE"] as const;
export type SlotKind = (typeof SLOT_KINDS)[number];

export const SLOT_KIND_LABELS: Record<SlotKind, string> = {
  DAILY: "Every day",
  WEEKDAY: "On a weekday",
  MONTH_DAY: "On a day of the month",
  DATE: "On one date",
};

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const INTEGER = /^[0-9]{1,3}$/;

/** One thing delivered on one kind of day. Only the field its kind needs is used; the others are ignored. */
export const templateSlotSchema = z
  .object({
    kind: z.enum(SLOT_KINDS),
    weekday: z.string(),
    monthDay: z.string(),
    onDate: z.string(),
    productId: z.string().check(z.minLength(1, "Choose a product.")),
    quantity: z
      .string()
      .check(
        z.refine(
          (v) => QUANTITY.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
          "Enter a quantity above 0 (up to 6 decimals).",
        ),
      ),
  })
  .check((ctx) => {
    const v = ctx.value;
    const fail = (path: string, message: string) =>
      ctx.issues.push({ code: "custom", message, input: v, path: [path] });
    if (v.kind === "WEEKDAY" && !(INTEGER.test(v.weekday) && +v.weekday >= 1 && +v.weekday <= 7)) {
      fail("weekday", "Choose the weekday.");
    }
    if (v.kind === "MONTH_DAY" && !(INTEGER.test(v.monthDay) && +v.monthDay >= 1 && +v.monthDay <= 31)) {
      fail("monthDay", "Enter a day from 1 to 31.");
    }
    if (v.kind === "DATE" && !isCalendarDate(v.onDate)) fail("onDate", "Enter the date.");
  });

export type TemplateSlotValues = z.infer<typeof templateSlotSchema>;

export const templateFormSchema = z
  .object({
    branchId: z.string(),
    warehouseId: z.string(),
    everyNWeeks: z.string(),
    startsOn: z.string().check(z.refine(isCalendarDate, "Enter the first day.")),
    endsOn: z.string(),
    memo: optionalText(500),
    slots: z.array(templateSlotSchema).check(z.minLength(1, "Add at least one delivery.")),
  })
  .check((ctx) => {
    const v = ctx.value;
    const fail = (path: string, message: string) =>
      ctx.issues.push({ code: "custom", message, input: v, path: [path] });
    if (!(INTEGER.test(v.everyNWeeks) && +v.everyNWeeks >= 1 && +v.everyNWeeks <= 52)) {
      fail("everyNWeeks", "Enter a number of weeks from 1 to 52.");
    }
    if (v.endsOn.trim()) {
      if (!isCalendarDate(v.endsOn.trim())) fail("endsOn", "Enter the last day, or leave it empty.");
      else if (isCalendarDate(v.startsOn) && v.endsOn.trim() < v.startsOn)
        fail("endsOn", "The last day is before the first.");
    }
  });

export type TemplateFormValues = z.infer<typeof templateFormSchema>;

/** The template form for a NEW template additionally needs where it delivers from. */
export function newTemplateFormSchema() {
  return templateFormSchema.check((ctx) => {
    const v = ctx.value;
    if (!v.branchId)
      ctx.issues.push({ code: "custom", message: "Choose the branch.", input: v, path: ["branchId"] });
    if (!v.warehouseId)
      ctx.issues.push({
        code: "custom",
        message: "Choose the warehouse the goods leave from.",
        input: v,
        path: ["warehouseId"],
      });
  });
}

export const TEMPLATE_FORM_FIELDS = [
  "branchId",
  "warehouseId",
  "everyNWeeks",
  "startsOn",
  "endsOn",
  "memo",
  "slots",
] as const;

export const TEMPLATE_ERROR_FIELDS: Record<string, FieldErrorRule<TemplateFormValues>> = {
  "SALES.RECURRING_ORDER_TEMPLATE_EXISTS": {
    field: "slots",
    message: "This customer already has a standing order. Edit it, or archive it first.",
  },
  "SALES.TEMPLATE_SCHEDULE_INVALID": {
    field: "slots",
    message:
      "The schedule is not valid: each delivery needs the day its kind asks for, and the last day cannot be before the first.",
  },
  "SALES.RECURRING_ORDER_TEMPLATE_ARCHIVED": {
    field: "slots",
    message: "This standing order was archived meanwhile and can no longer be edited. Create a new one.",
  },
};

export const EMPTY_SLOT: TemplateSlotValues = {
  kind: "WEEKDAY",
  weekday: "1",
  monthDay: "",
  onDate: "",
  productId: "",
  quantity: "",
};

export function templateFormDefaults(
  defaults: { branchId: string; warehouseId: string },
  today: string,
): TemplateFormValues {
  return {
    branchId: defaults.branchId,
    warehouseId: defaults.warehouseId,
    everyNWeeks: "1",
    startsOn: today,
    endsOn: "",
    memo: "",
    slots: [{ ...EMPTY_SLOT }],
  };
}

/** An existing template as form values, for editing. */
export function templateToFormValues(
  template: components["schemas"]["RecurringOrderTemplateResponse"],
): TemplateFormValues {
  return {
    branchId: template.branchId,
    warehouseId: template.warehouseId,
    everyNWeeks: String(template.everyNWeeks),
    startsOn: template.startsOn,
    endsOn: template.endsOn ?? "",
    memo: template.memo ?? "",
    slots: template.slots.map((slot) => ({
      kind: slot.kind,
      weekday: slot.weekday === null ? "" : String(slot.weekday),
      monthDay: slot.monthDay === null ? "" : String(slot.monthDay),
      onDate: slot.onDate ?? "",
      productId: slot.productId,
      quantity: trimDecimal(slot.quantity),
    })),
  };
}

function toSlotRequests(values: TemplateFormValues, uomOf: (productId: string) => string) {
  return values.slots.map((slot) => ({
    kind: slot.kind,
    weekday: slot.kind === "WEEKDAY" ? Number(slot.weekday) : undefined,
    monthDay: slot.kind === "MONTH_DAY" ? Number(slot.monthDay) : undefined,
    onDate: slot.kind === "DATE" ? slot.onDate : undefined,
    productId: slot.productId,
    uomId: uomOf(slot.productId),
    quantity: formatDecimal(parseDecimal(slot.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
  }));
}

/** Every-N-weeks only means something for weekday slots; a template without any sends 1. */
function everyNWeeksOf(values: TemplateFormValues): number {
  return values.slots.some((s) => s.kind === "WEEKDAY") ? Number(values.everyNWeeks) : 1;
}

export function toCreateTemplateRequest(
  values: TemplateFormValues,
  customerId: string,
  organizationId: string,
  uomOf: (productId: string) => string,
): EveryField<CreateRequest> {
  return {
    organizationId,
    customerId,
    branchId: values.branchId,
    warehouseId: values.warehouseId,
    everyNWeeks: everyNWeeksOf(values),
    startsOn: values.startsOn,
    endsOn: values.endsOn.trim() || undefined,
    memo: values.memo?.trim() || undefined,
    slots: toSlotRequests(values, uomOf),
  };
}

export function toUpdateTemplateRequest(
  values: TemplateFormValues,
  uomOf: (productId: string) => string,
): EveryField<UpdateRequest> {
  return {
    everyNWeeks: everyNWeeksOf(values),
    startsOn: values.startsOn,
    endsOn: values.endsOn.trim() || undefined,
    memo: values.memo?.trim() || undefined,
    slots: toSlotRequests(values, uomOf),
  };
}

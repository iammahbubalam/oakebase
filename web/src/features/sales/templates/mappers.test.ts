import { describe, expect, it } from "vitest";
import { describeWhen, splitTemplates, toSlotRows, weekdayName, type Template } from "./mappers";

const slot = (over: Partial<Template["slots"][number]> = {}): Template["slots"][number] => ({
  kind: "WEEKDAY",
  weekday: 1,
  monthDay: null,
  onDate: null,
  productId: "p-1",
  productCode: "MILK",
  productName: "Fresh milk",
  uomId: "u-l",
  uomCode: "L",
  quantity: "5.000000",
  ...over,
});
const template = (over: Partial<Template> = {}): Template =>
  ({
    id: "t-1",
    status: "ACTIVE",
    everyNWeeks: 1,
    updatedAt: "2026-10-01T00:00:00Z",
    slots: [slot()],
    ...over,
  }) as Template;

describe("describeWhen", () => {
  it("says each kind of day in words", () => {
    expect(describeWhen(slot({ kind: "DAILY", weekday: null }))).toBe("Every day");
    expect(describeWhen(slot({ weekday: 1 }))).toBe("Every Monday");
    expect(describeWhen(slot({ weekday: 7 }), 2)).toBe("Every 2 weeks on Sunday");
    expect(describeWhen(slot({ kind: "MONTH_DAY", weekday: null, monthDay: 15 }))).toBe(
      "On day 15 of each month",
    );
    expect(describeWhen(slot({ kind: "DATE", weekday: null, onDate: "2026-12-25" }))).toBe("On 2026-12-25");
  });

  it("weekday numbers follow the backend: 1 is Monday, 7 is Sunday", () => {
    expect(weekdayName(1)).toBe("Monday");
    expect(weekdayName(7)).toBe("Sunday");
    expect(weekdayName(null)).toBe("?");
    expect(weekdayName(8)).toBe("?");
  });
});

describe("toSlotRows", () => {
  it("lists when and what, with the quantity tidied", () => {
    expect(toSlotRows(template())).toEqual([{ when: "Every Monday", what: "5 L Fresh milk" }]);
  });
});

describe("splitTemplates", () => {
  it("the live one is the one not archived; archived ones are history, newest first", () => {
    const { live, archived } = splitTemplates([
      template({ id: "old", status: "ARCHIVED", updatedAt: "2026-01-01T00:00:00Z" }),
      template({ id: "paused", status: "PAUSED" }),
      template({ id: "older", status: "ARCHIVED", updatedAt: "2025-01-01T00:00:00Z" }),
    ]);
    expect(live?.id).toBe("paused");
    expect(archived.map((t) => t.id)).toEqual(["old", "older"]);
  });

  it("no live template when all are archived or none exist", () => {
    expect(splitTemplates([]).live).toBeNull();
    expect(splitTemplates([template({ status: "ARCHIVED" })]).live).toBeNull();
  });
});

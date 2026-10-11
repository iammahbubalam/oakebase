import { describe, expect, it } from "vitest";
import {
  newTemplateFormSchema,
  templateFormDefaults,
  templateFormSchema,
  templateToFormValues,
  toCreateTemplateRequest,
  toUpdateTemplateRequest,
  type TemplateFormValues,
} from "./schemas";

const valid = (over: Partial<TemplateFormValues> = {}): TemplateFormValues => ({
  ...templateFormDefaults({ branchId: "b-1", warehouseId: "w-1" }, "2026-10-12"),
  slots: [{ kind: "WEEKDAY", weekday: "1", monthDay: "", onDate: "", productId: "p-1", quantity: "5" }],
  ...over,
});
const issue = (values: TemplateFormValues, path: string, schema = templateFormSchema) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;
const slotWith = (over: object) => [{ ...valid().slots[0]!, ...over }];

describe("standing order form", () => {
  it("a weekday delivery is valid", () => {
    expect(templateFormSchema.safeParse(valid()).success).toBe(true);
  });

  it("needs at least one delivery", () => {
    expect(issue(valid({ slots: [] }), "slots")).toBe("Add at least one delivery.");
  });

  it("each kind asks for exactly its own day and ignores the others", () => {
    expect(issue(valid({ slots: slotWith({ kind: "WEEKDAY", weekday: "9" }) }), "slots.0.weekday")).toBe(
      "Choose the weekday.",
    );
    expect(
      issue(valid({ slots: slotWith({ kind: "MONTH_DAY", monthDay: "32" }) }), "slots.0.monthDay"),
    ).toMatch(/1 to 31/);
    expect(issue(valid({ slots: slotWith({ kind: "DATE", onDate: "2026-02-30" }) }), "slots.0.onDate")).toBe(
      "Enter the date.",
    );
    // DAILY needs nothing; stray values under it do not matter.
    expect(
      templateFormSchema.safeParse(
        valid({ slots: slotWith({ kind: "DAILY", weekday: "garbage", onDate: "x" }) }),
      ).success,
    ).toBe(true);
  });

  it("quantity above 0 with at most 6 decimals; a product must be chosen", () => {
    expect(issue(valid({ slots: slotWith({ quantity: "0" }) }), "slots.0.quantity")).toMatch(/above 0/);
    expect(issue(valid({ slots: slotWith({ productId: "" }) }), "slots.0.productId")).toBe(
      "Choose a product.",
    );
  });

  it("every-N-weeks 1 to 52; the last day not before the first", () => {
    expect(issue(valid({ everyNWeeks: "0" }), "everyNWeeks")).toMatch(/1 to 52/);
    expect(issue(valid({ everyNWeeks: "53" }), "everyNWeeks")).toMatch(/1 to 52/);
    expect(issue(valid({ endsOn: "2026-10-11" }), "endsOn")).toBe("The last day is before the first.");
    expect(issue(valid({ endsOn: "2026-10-12" }), "endsOn")).toBeUndefined();
    expect(issue(valid({ endsOn: "soon" }), "endsOn")).toMatch(/last day/);
  });

  it("a new standing order also needs where it delivers from", () => {
    const schema = newTemplateFormSchema();
    const none = valid({ branchId: "", warehouseId: "" });
    expect(issue(none, "branchId", schema)).toBe("Choose the branch.");
    expect(issue(none, "warehouseId", schema)).toMatch(/warehouse/);
  });
});

describe("standing order requests", () => {
  const uomOf = () => "u-l";

  it("create: a weekday slot sends only the weekday; every-N-weeks is kept", () => {
    const request = toCreateTemplateRequest(
      valid({ everyNWeeks: "2", endsOn: "2027-01-01", memo: " note " }),
      "c-1",
      "org-1",
      uomOf,
    );
    expect(request).toMatchObject({
      organizationId: "org-1",
      customerId: "c-1",
      branchId: "b-1",
      warehouseId: "w-1",
      everyNWeeks: 2,
      startsOn: "2026-10-12",
      endsOn: "2027-01-01",
      memo: "note",
    });
    expect(request.slots).toEqual([
      {
        kind: "WEEKDAY",
        weekday: 1,
        monthDay: undefined,
        onDate: undefined,
        productId: "p-1",
        uomId: "u-l",
        quantity: "5.000000",
      },
    ]);
  });

  it("every-N-weeks is 1 when no slot is a weekday slot", () => {
    const values = valid({ everyNWeeks: "4", slots: slotWith({ kind: "DAILY" }) });
    expect(toCreateTemplateRequest(values, "c-1", "org-1", uomOf).everyNWeeks).toBe(1);
  });

  it("update carries no customer, branch or warehouse (the backend does not change them)", () => {
    const request = toUpdateTemplateRequest(valid(), uomOf);
    expect(Object.keys(request).sort()).toEqual(["endsOn", "everyNWeeks", "memo", "slots", "startsOn"]);
    expect(request.endsOn).toBeUndefined();
  });

  it("an existing template round-trips into the form", () => {
    const values = templateToFormValues({
      branchId: "b-1",
      warehouseId: "w-1",
      everyNWeeks: 2,
      startsOn: "2026-10-12",
      endsOn: null,
      memo: null,
      slots: [
        {
          kind: "MONTH_DAY",
          weekday: null,
          monthDay: 15,
          onDate: null,
          productId: "p-1",
          quantity: "2.500000",
        },
      ],
    } as never);
    expect(values).toMatchObject({ everyNWeeks: "2", endsOn: "", memo: "" });
    expect(values.slots[0]).toMatchObject({
      kind: "MONTH_DAY",
      monthDay: "15",
      weekday: "",
      quantity: "2.5",
    });
  });
});

describe("quantities in the edit form", () => {
  it("whole numbers keep their zeros (100 stays 100, not 1)", () => {
    const values = templateToFormValues({
      branchId: "b",
      warehouseId: "w",
      everyNWeeks: 1,
      startsOn: "2026-10-12",
      endsOn: null,
      memo: null,
      slots: [
        {
          kind: "DAILY",
          weekday: null,
          monthDay: null,
          onDate: null,
          productId: "p",
          quantity: "100.000000",
        },
        { kind: "DAILY", weekday: null, monthDay: null, onDate: null, productId: "p", quantity: "100" },
        { kind: "DAILY", weekday: null, monthDay: null, onDate: null, productId: "p", quantity: "0.500000" },
      ],
    } as never);
    expect(values.slots.map((s) => s.quantity)).toEqual(["100", "100", "0.5"]);
  });
});

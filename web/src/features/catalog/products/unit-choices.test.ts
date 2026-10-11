import { describe, expect, it } from "vitest";
import { unitChoices } from "./unit-choices";

const units = [
  { id: "u-pcs", code: "PCS" },
  { id: "u-case", code: "CASE" },
  { id: "u-box", code: "BOX" },
  { id: "u-kg", code: "KG" },
];

describe("unitChoices", () => {
  it("a product without conversions has only its base unit", () => {
    expect(unitChoices("u-pcs", [], units)).toEqual([{ id: "u-pcs", code: "PCS", isBase: true }]);
  });

  it("the base unit comes first, then the others by code, whichever direction the conversion was entered", () => {
    const choices = unitChoices(
      "u-pcs",
      [
        { fromUomId: "u-case", toUomId: "u-pcs" }, // 1 case = 12 pcs
        { fromUomId: "u-pcs", toUomId: "u-box" }, // entered the other way round
      ],
      units,
    );
    expect(choices.map((c) => c.code)).toEqual(["PCS", "BOX", "CASE"]);
    expect(choices.map((c) => c.isBase)).toEqual([true, false, false]);
  });

  it("a conversion between two other units is not offered, and a unit is listed once", () => {
    const choices = unitChoices(
      "u-pcs",
      [
        { fromUomId: "u-case", toUomId: "u-box" },
        { fromUomId: "u-case", toUomId: "u-pcs" },
        { fromUomId: "u-pcs", toUomId: "u-case" },
      ],
      units,
    );
    expect(choices.map((c) => c.code)).toEqual(["PCS", "CASE"]);
  });

  it("a unit the list does not know (archived) is left out rather than shown as an id", () => {
    expect(
      unitChoices("u-pcs", [{ fromUomId: "u-gone", toUomId: "u-pcs" }], units).map((c) => c.code),
    ).toEqual(["PCS"]);
  });
});

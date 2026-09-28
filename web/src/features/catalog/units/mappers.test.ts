import { describe, expect, it } from "vitest";
import { toUnitRow } from "./mappers";

describe("toUnitRow", () => {
  it("keeps what the list shows and the version for the edit", () => {
    expect(toUnitRow({ id: "u1", code: "CRATE", name: "Crate", status: "ACTIVE", version: 2 })).toEqual({
      id: "u1",
      code: "CRATE",
      name: "Crate",
      status: "ACTIVE",
      version: 2,
    });
  });
});

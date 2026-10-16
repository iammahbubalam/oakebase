import { describe, expect, it } from "vitest";
import { sortLocationTypes, toLocationTypeRow, type LocationTypeView } from "./mappers";
import {
  locationTypeFormDefaults,
  newLocationTypeFormSchema,
  toCreateLocationTypeRequest,
  toUpdateLocationTypeRequest,
} from "./schemas";

const view = (over: Partial<LocationTypeView>): LocationTypeView => ({
  id: "t",
  organizationId: null,
  code: "T",
  name: "T",
  capabilities: [],
  status: "ACTIVE",
  version: 0,
  ...over,
});

describe("location types", () => {
  it("a type without an organization is built in and shared", () => {
    expect(toLocationTypeRow(view({})).system).toBe(true);
    expect(toLocationTypeRow(view({ organizationId: "o" })).system).toBe(false);
  });

  it("list the company's own first, active before archived, then by name", () => {
    const rows = [
      view({ id: "a", name: "Warehouse" }),
      view({ id: "b", name: "Cold room", organizationId: "o" }),
      view({ id: "c", name: "Zzz", organizationId: "o", status: "ARCHIVED" }),
      view({ id: "d", name: "Store" }),
    ].map(toLocationTypeRow);
    expect(sortLocationTypes(rows).map((r) => r.id)).toEqual(["b", "d", "a", "c"]);
  });

  it("the form needs a code (when new) and a name; the requests keep only known switches", () => {
    const base = {
      ...locationTypeFormDefaults(),
      code: "cold",
      name: " Cold room ",
      capabilities: ["HOLD_STOCK", "MAKE_CHEESE"],
    };
    expect(newLocationTypeFormSchema().safeParse(base).success).toBe(true);
    expect(newLocationTypeFormSchema().safeParse({ ...base, code: "" }).error?.issues[0]?.message).toBe(
      "Enter a code.",
    );
    expect(newLocationTypeFormSchema().safeParse({ ...base, name: "" }).success).toBe(false);
    expect(toCreateLocationTypeRequest(base, "org-1")).toEqual({
      organizationId: "org-1",
      code: "COLD",
      name: "Cold room",
      capabilities: ["HOLD_STOCK"],
    });
    expect(toUpdateLocationTypeRequest(base)).toEqual({ name: "Cold room", capabilities: ["HOLD_STOCK"] });
  });
});

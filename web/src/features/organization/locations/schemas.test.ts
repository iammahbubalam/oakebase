import { describe, expect, it } from "vitest";
import type { LocationRow } from "./mappers";
import {
  NEW_UNIT,
  locationFormDefaults,
  locationFormSchema,
  locationToFormValues,
  newLocationFormSchema,
  toCreateLocationRequest,
  toUpdateLocationRequest,
  type LocationFormValues,
} from "./schemas";

const types = [{ id: "t-store", capabilities: ["HOLD_STOCK", "SELL", "RECEIVE"] }];
const valid = (over: Partial<LocationFormValues> = {}): LocationFormValues => ({
  ...locationFormDefaults(types),
  code: "gul",
  name: " Gulshan shop ",
  ...over,
});
const issue = (values: LocationFormValues, path: string, schema = newLocationFormSchema()) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("the location form", () => {
  it("with exactly one type, chooses it and starts with its switches", () => {
    expect(locationFormDefaults(types)).toMatchObject({
      locationTypeId: "t-store",
      capabilities: ["HOLD_STOCK", "SELL", "RECEIVE"],
    });
    expect(locationFormDefaults([...types, { id: "t-2", capabilities: [] }]).locationTypeId).toBe("");
  });

  it("a complete form is valid; the code is required and well-formed only for a new place", () => {
    expect(newLocationFormSchema().safeParse(valid()).success).toBe(true);
    expect(issue(valid({ code: "" }), "code")).toBe("Enter a code.");
    expect(issue(valid({ code: "no spaces" }), "code")).toMatch(/Letters, digits/);
    expect(issue(valid({ code: "A".repeat(21) }), "code")).toMatch(/At most 20/);
    expect(locationFormSchema.safeParse(valid({ code: "" })).success).toBe(true); // editing: the code is fixed
  });

  it("needs a name and a type", () => {
    expect(issue(valid({ name: "  " }), "name")).toBe("Enter a name.");
    expect(issue(valid({ locationTypeId: "" }), "locationTypeId")).toBe("Choose a type.");
  });

  it("a new org unit made along with the place needs its kind, code and name", () => {
    const values = valid({ operatedBy: NEW_UNIT });
    expect(issue(values, "newUnitKind")).toMatch(/what kind/);
    expect(issue(values, "newUnitCode")).toBe("Enter a code.");
    expect(issue(values, "newUnitName")).toBe("Enter the unit's name.");
    expect(
      newLocationFormSchema().safeParse({
        ...values,
        newUnitKind: "Branch",
        newUnitCode: "gul-b",
        newUnitName: "Gulshan branch",
      }).success,
    ).toBe(true);
  });

  it("an email must look like one; empty is fine", () => {
    expect(issue(valid({ email: "nope" }), "email")).toMatch(/email address/);
    expect(issue(valid({ email: "" }), "email")).toBeUndefined();
  });
});

describe("the requests", () => {
  it("create: code upper-cased, empty parent and unit left out, address parts null when empty, only known switches", () => {
    const request = toCreateLocationRequest(
      valid({ city: "Dhaka", capabilities: ["SELL", "MAKE_CHEESE"] }),
      "org-1",
    );
    expect(request).toEqual({
      organizationId: "org-1",
      code: "GUL",
      name: "Gulshan shop",
      parentLocationId: undefined,
      locationTypeId: "t-store",
      operatedByOrgUnitId: undefined,
      newOrgUnit: undefined,
      capabilities: ["SELL"],
      address: { line1: null, line2: null, city: "Dhaka", district: null, postalCode: null, country: null },
      phone: undefined,
      email: undefined,
    });
  });

  it("create with a new org unit sends that and never also an existing one (the backend refuses both)", () => {
    const request = toCreateLocationRequest(
      valid({
        operatedBy: NEW_UNIT,
        newUnitKind: "branch",
        newUnitCode: "gul-b",
        newUnitName: "Gulshan branch",
        parentLocationId: "p-1",
      }),
      "org-1",
    );
    expect(request.operatedByOrgUnitId).toBeUndefined();
    expect(request.newOrgUnit).toEqual({
      kind: "BRANCH",
      code: "GUL-B",
      name: "Gulshan branch",
      parentOrgUnitId: undefined,
    });
    expect(request.parentLocationId).toBe("p-1");
  });

  it("create with an existing org unit sends its id and no new unit", () => {
    const request = toCreateLocationRequest(valid({ operatedBy: "u-1" }), "org-1");
    expect(request.operatedByOrgUnitId).toBe("u-1");
    expect(request.newOrgUnit).toBeUndefined();
  });

  it("update names every field of the record (a PUT replaces it) and carries the structure unchanged", () => {
    const row = {
      code: "GUL",
      name: "Gulshan shop",
      typeId: "t-store",
      parentLocationId: "p-1",
      operatedByOrgUnitId: "u-1",
      capabilities: ["HOLD_STOCK", "SELL"],
      address: {
        line1: "12 Mirpur Road",
        line2: null,
        city: "Dhaka",
        district: null,
        postalCode: null,
        country: null,
      },
      phone: "0170",
      email: null,
    } as unknown as LocationRow;
    const request = toUpdateLocationRequest({ ...locationToFormValues(row), name: "Gulshan flagship" });
    expect(Object.keys(request).sort()).toEqual([
      "address",
      "capabilities",
      "email",
      "locationTypeId",
      "name",
      "operatedByOrgUnitId",
      "parentLocationId",
      "phone",
    ]);
    expect(request).toMatchObject({
      name: "Gulshan flagship",
      parentLocationId: "p-1",
      operatedByOrgUnitId: "u-1",
      locationTypeId: "t-store",
      capabilities: ["HOLD_STOCK", "SELL"],
      phone: "0170",
      email: undefined,
    });
    expect(request.address?.line1).toBe("12 Mirpur Road");
  });
});

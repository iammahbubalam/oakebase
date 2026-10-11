import { describe, expect, it } from "vitest";
import { dateParam, dateRangeToInstants, idParam } from "./filter-fields";
import { parseSearchParams } from "./search-params";

const FIELDS = { id: idParam(), from: dateParam(), to: dateParam() };
const UUID = "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d";

describe("URL parameters of ids and dates (rule D4)", () => {
  it("keeps a valid id and valid dates", () => {
    expect(parseSearchParams(FIELDS, { id: UUID, from: "2026-10-01", to: "2026-10-31" })).toEqual({
      id: UUID,
      from: "2026-10-01",
      to: "2026-10-31",
    });
  });

  it("a malformed value reads as not set — never an error page", () => {
    const parsed = parseSearchParams(FIELDS, {
      id: "abc",
      from: "2026-02-30",
      to: "yesterday",
    });
    expect(parsed).toEqual({ id: undefined, from: undefined, to: undefined });
  });

  it("trims, takes the first of a repeated parameter, and survives a missing one", () => {
    expect(parseSearchParams(FIELDS, { id: [` ${UUID} `, "x"] }).id).toBe(UUID);
    expect(parseSearchParams(FIELDS, {}).from).toBeUndefined();
    expect(parseSearchParams(FIELDS, { from: "" }).from).toBeUndefined();
  });

  it("an id of the wrong shape is rejected even when it looks id-like", () => {
    for (const bad of [
      "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9",
      `${UUID}0`,
      "'; DROP TABLE x;--",
      UUID.replace("-", ""),
    ]) {
      expect(parseSearchParams(FIELDS, { id: bad }).id, bad).toBeUndefined();
    }
  });
});

describe("dateRangeToInstants", () => {
  it("turns the dates into the organization's day boundaries and leaves everything else alone", () => {
    expect(
      dateRangeToInstants({ from: "2026-10-01", to: "2026-10-31", supplierId: "s1" }, "Asia/Dhaka"),
    ).toEqual({
      from: "2026-09-30T18:00:00.000Z",
      to: "2026-10-31T17:59:59.999Z",
      supplierId: "s1",
    });
  });

  it("leaves out what is not set (no `from: undefined` key to confuse cache keys)", () => {
    const out = dateRangeToInstants({ to: "2026-10-31" }, null);
    expect(Object.keys(out)).toEqual(["to"]);
    expect(dateRangeToInstants({}, "Asia/Dhaka")).toEqual({});
  });
});

import { describe, expect, it } from "vitest";
import * as z from "zod/mini";
import { parseSearchParams, toSearchString } from "./search-params";

const fields = {
  stage: z.optional(z.enum(["LEAD", "PROSPECT", "CUSTOMER"])),
  q: z.optional(z.string().check(z.maxLength(100))),
  tab: z._default(z.enum(["details", "prices"]), "details"),
};

describe("parseSearchParams", () => {
  it("keeps what the page understands and drops the rest", () => {
    expect(parseSearchParams(fields, { stage: "CUSTOMER", x: "1" })).toEqual({
      stage: "CUSTOMER",
      q: undefined,
      tab: "details",
    });
  });

  it("falls back to the default for a malformed value — never an error", () => {
    expect(parseSearchParams(fields, { stage: "nonsense", tab: "hacked" })).toEqual({
      stage: undefined,
      q: undefined,
      tab: "details",
    });
  });

  it("uses the first of repeated values", () => {
    expect(parseSearchParams(fields, { stage: ["LEAD", "CUSTOMER"] }).stage).toBe("LEAD");
  });

  it("rejects values outside the field's limits", () => {
    expect(parseSearchParams(fields, { q: "x".repeat(101) }).q).toBeUndefined();
    expect(parseSearchParams(fields, { q: "milk" }).q).toBe("milk");
  });
});

describe("toSearchString", () => {
  it("drops empty values and sorts keys, so the same filters make the same URL", () => {
    expect(toSearchString({ stage: "LEAD", q: "", tab: undefined, a: null, b: 2 })).toBe("?b=2&stage=LEAD");
    expect(toSearchString({ q: "" })).toBe("");
  });

  it("encodes values", () => {
    expect(toSearchString({ q: "milk & ghee" })).toBe("?q=milk+%26+ghee");
  });
});

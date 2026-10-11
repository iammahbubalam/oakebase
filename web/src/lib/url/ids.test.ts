import { describe, expect, it } from "vitest";
import { isUuid } from "./ids";

describe("isUuid", () => {
  it("accepts an id and rejects anything else a URL can carry", () => {
    expect(isUuid("0192f3a4-5b6c-7d8e-9f01-23456789abcd")).toBe(true);
    for (const bad of ["abc", "", "../../etc", "0192f3a4-5b6c-7d8e-9f01-23456789abcg", "<script>"]) {
      expect(isUuid(bad)).toBe(false);
    }
  });
});

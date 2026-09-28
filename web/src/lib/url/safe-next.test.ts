import { describe, expect, it } from "vitest";
import { safeNext } from "./safe-next";

describe("safeNext", () => {
  it("keeps a same-site path", () => {
    expect(safeNext("/sales?status=DRAFT")).toBe("/sales?status=DRAFT");
  });

  it.each(["https://evil.example", "//evil.example", "/\\evil.example", "javascript:alert(1)", "", null])(
    "refuses %s (would be an open redirect)",
    (next) => {
      expect(safeNext(next)).toBe("/");
    },
  );
});

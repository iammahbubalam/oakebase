import { describe, expect, it } from "vitest";
import { normalizePhone, isValidPhone } from "./phone";
import { stageCommands } from "./stage";

describe("stage commands mirror the backend's transitions", () => {
  it.each([
    ["LEAD", ["qualify", "convert", "deactivate"]],
    ["PROSPECT", ["convert", "deactivate"]],
    ["CUSTOMER", ["deactivate"]],
    ["INACTIVE", ["reactivate", "convert"]],
  ] as const)("%s → %j", (stage, commands) => {
    expect(stageCommands(stage, false)).toEqual(commands);
  });

  it("an archived customer changes no stage", () => {
    expect(stageCommands("LEAD", true)).toEqual([]);
  });
});

describe("phone numbers", () => {
  it("normalise the way the backend does", () => {
    expect(normalizePhone("01711-000 000")).toBe("01711000000");
    expect(normalizePhone("+880 (1711) 000.000")).toBe("+8801711000000");
  });

  it("refuse what the backend refuses", () => {
    expect(normalizePhone("12345")).toBeNull();
    expect(normalizePhone("0171A000000")).toBeNull();
    expect(isValidPhone("")).toBe(true);
    expect(isValidPhone("abc")).toBe(false);
  });
});

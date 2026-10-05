import { describe, expect, it } from "vitest";
import { Permission } from "@/generated/permissions";
import { MODULE_PERMISSIONS, PERMISSION_MODULE_LABELS } from "./permissions";

describe("permissions catalog grouping", () => {
  it("groups all 46 permissions without duplicates", () => {
    const allCodes = MODULE_PERMISSIONS.flatMap((g) => g.permissions.map((p) => p.code));
    const uniqueCodes = new Set(allCodes);
    expect(allCodes.length).toBe(46);
    expect(uniqueCodes.size).toBe(46);
  });

  it("contains every generated permission constant", () => {
    const catalogCodes = new Set(MODULE_PERMISSIONS.flatMap((g) => g.permissions.map((p) => p.code)));
    for (const code of Object.values(Permission)) {
      expect(catalogCodes.has(code)).toBe(true);
    }
  });

  it("has label for all module groups", () => {
    for (const group of MODULE_PERMISSIONS) {
      expect(PERMISSION_MODULE_LABELS[group.module]).toBeDefined();
      expect(group.label).toBe(PERMISSION_MODULE_LABELS[group.module]);
    }
  });
});

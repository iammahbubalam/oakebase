import { describe, expect, it } from "vitest";
import { LIFECYCLE_STATUS, type LifecycleStatus } from "./lifecycle-status";
import type { StatusMeta } from "./status";

describe("lifecycle status", () => {
  it("uses the business words", () => {
    expect(LIFECYCLE_STATUS.ACTIVE.label).toBe("Active");
    expect(LIFECYCLE_STATUS.ARCHIVED.label).toBe("Archived");
  });

  it("covers every status the backend sends — a missing one does not compile", () => {
    // @ts-expect-error — ARCHIVED has no label: exactly the mistake the type must catch
    const incomplete = { ACTIVE: { label: "Active", tone: "success" } } satisfies Record<
      LifecycleStatus,
      StatusMeta
    >;
    expect(Object.keys(incomplete)).toHaveLength(1);
  });
});

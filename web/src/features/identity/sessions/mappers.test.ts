import { describe, expect, it } from "vitest";
import { sortSessions, toMySessionRow, truncateDeviceId, type SessionView } from "./mappers";

const sampleSessionView: SessionView = {
  id: "ses-1",
  device: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
  lastSeenFrom: "192.168.1.10",
  signedInAt: "2026-10-05T08:00:00.000Z",
  lastUsedAt: "2026-10-05T09:30:00.000Z",
  expiresAt: "2026-10-12T08:00:00.000Z",
  current: true,
};

describe("sessions mappers", () => {
  it("maps SessionView to MySessionRow with truncated device label", () => {
    const row = toMySessionRow(sampleSessionView);
    expect(row.id).toBe("ses-1");
    expect(row.deviceLabel).toBe("Mozilla/5.…t/537.36");
    expect(row.lastSeenFrom).toBe("192.168.1.10");
    expect(row.signedInAt).toBe("2026-10-05T08:00:00.000Z");
  });

  it("handles null device", () => {
    expect(truncateDeviceId(null)).toBe("Unknown device");
  });

  it("keeps short device names intact", () => {
    expect(truncateDeviceId("Chrome on Mac")).toBe("Chrome on Mac");
  });

  it("carries which session is the caller's own", () => {
    expect(toMySessionRow(sampleSessionView).current).toBe(true);
    expect(toMySessionRow({ ...sampleSessionView, current: false }).current).toBe(false);
  });

  it("lists the session in use first, then the most recently used", () => {
    const row = (id: string, current: boolean, lastUsedAt: string | null) =>
      toMySessionRow({ ...sampleSessionView, id, current, lastUsedAt });
    const sorted = sortSessions([
      row("old", false, "2026-10-01T00:00:00Z"),
      row("mine", true, "2026-09-01T00:00:00Z"),
      row("recent", false, "2026-10-05T00:00:00Z"),
    ]);
    expect(sorted.map((r) => r.id)).toEqual(["mine", "recent", "old"]);
  });
});

import type { components } from "@/generated/schema";

export type SessionView = components["schemas"]["SessionView"];

export type MySessionRow = {
  id: string;
  device: string | null;
  deviceLabel: string;
  lastSeenFrom: string | null;
  signedInAt: string;
  lastUsedAt: string | null;
  expiresAt: string;
  /** The session this page is being viewed from (`SessionView.current`, F-003). */
  current: boolean;
};

export function truncateDeviceId(device: string | null): string {
  if (!device) return "Unknown device";
  if (device.length <= 24) return device;
  return `${device.slice(0, 10)}…${device.slice(-8)}`;
}

export function toMySessionRow(view: SessionView): MySessionRow {
  return {
    id: view.id,
    device: view.device,
    deviceLabel: truncateDeviceId(view.device),
    lastSeenFrom: view.lastSeenFrom,
    signedInAt: view.signedInAt,
    lastUsedAt: view.lastUsedAt,
    expiresAt: view.expiresAt,
    current: view.current,
  };
}

/** The session in use first, then the most recently used. */
export function sortSessions(rows: readonly MySessionRow[]): MySessionRow[] {
  return [...rows].sort(
    (a, b) =>
      Number(b.current) - Number(a.current) ||
      (b.lastUsedAt ?? b.signedInAt).localeCompare(a.lastUsedAt ?? a.signedInAt),
  );
}

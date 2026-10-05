import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";

export type UserStatus = components["schemas"]["UserView"]["status"];

export const USER_STATUS = {
  ACTIVE: { label: "Active", tone: "success" },
  DISABLED: { label: "Disabled", tone: "neutral" },
  LOCKED: { label: "Locked", tone: "danger" },
} as const satisfies Record<UserStatus, StatusMeta>;

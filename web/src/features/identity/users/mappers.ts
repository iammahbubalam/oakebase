import type { components } from "@/generated/schema";
import type { UserStatus } from "./status";

export type UserView = components["schemas"]["UserView"];

export type UserRow = {
  id: string;
  username: string;
  displayName: string;
  status: UserStatus;
  lockedUntil: string | null;
  lastLoginAt: string | null;
};

export function toUserRow(view: UserView): UserRow {
  return {
    id: view.id,
    username: view.username,
    displayName: view.displayName,
    status: view.status,
    lockedUntil: view.lockedUntil,
    lastLoginAt: view.lastLoginAt,
  };
}

export function toUserDetail(view: UserView): UserRow {
  return toUserRow(view);
}

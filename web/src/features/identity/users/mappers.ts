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
  /** The caller may administer this account (reset its password, disable or enable it, end its sessions, revoke its roles). */
  manageable: boolean;
};

export function toUserRow(view: UserView): UserRow {
  return {
    id: view.id,
    username: view.username,
    displayName: view.displayName,
    status: view.status,
    lockedUntil: view.lockedUntil,
    lastLoginAt: view.lastLoginAt,
    manageable: view.manageable,
  };
}

export function toUserDetail(view: UserView): UserRow {
  return toUserRow(view);
}

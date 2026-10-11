import type { PermissionCode } from "@/generated/permissions";

/**
 * Who is signed in and what they hold — the minimum the UI needs from `/me` (built in
 * data/session/get-session.ts). No flat permission list: it is scope-blind, and a button decided
 * from it would show where the backend refuses (MeController).
 */
export type Session = {
  userId: string;
  displayName: string;
  superAdmin: boolean;
  /** The user's own organization; null only for a super admin who belongs to none. */
  organization: { id: string; code: string; name: string; timezone: string; baseCurrency: string } | null;
  grants: readonly Grant[];
};

export type Grant = {
  permission: string;
  scopeType: "ORGANIZATION" | "BRANCH" | "WAREHOUSE";
  scopeId: string;
};

/** Where an action happens. Branches and warehouses carry their organization, so a grant there covers them. */
export type Scope =
  { type: "ORGANIZATION"; id: string } | { type: "BRANCH" | "WAREHOUSE"; id: string; organizationId: string };

/**
 * Whether the user may do `permission` at `scope` — the backend's own rule
 * (AuthorizationServiceImpl + OrganizationScopeHierarchy), so the UI hides exactly what would fail:
 * 1. a super admin may do everything (their `grants` are empty by design);
 * 2. a grant at exactly that scope;
 * 3. a grant at the organization that owns the branch or warehouse.
 * A branch grant does not cover warehouses: warehouses hang off the organization.
 * This only hides; the backend decides (rule F3).
 */
export function can(session: Session, permission: PermissionCode, scope: Scope): boolean {
  if (session.superAdmin) return true;
  return session.grants.some(
    (g) =>
      g.permission === permission &&
      ((g.scopeType === scope.type && g.scopeId === scope.id) ||
        (scope.type !== "ORGANIZATION" &&
          g.scopeType === "ORGANIZATION" &&
          g.scopeId === scope.organizationId)),
  );
}

/**
 * Whether the user holds `permission` anywhere in the organization — for showing a menu entry or
 * a whole section, never a button. Branch and warehouse grants count when the organization is the
 * user's own: `GrantView` carries no organization id, and staff are only ever granted scopes
 * inside the organization they belong to.
 */
export function canAnywhere(session: Session, permission: PermissionCode, organizationId: string): boolean {
  if (session.superAdmin) return true;
  return session.grants.some(
    (g) =>
      g.permission === permission &&
      (g.scopeType === "ORGANIZATION"
        ? g.scopeId === organizationId
        : session.organization?.id === organizationId),
  );
}

/** The scope of one warehouse, for `can()` — warehouses hang off the organization. */
export function warehouseScope(organizationId: string, warehouseId: string): Scope {
  return { type: "WAREHOUSE", id: warehouseId, organizationId };
}

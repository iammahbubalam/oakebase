import type { PermissionCode } from "@/generated/permissions";
import { locationChain, orgUnitChain, type Structure } from "./access-chain";

export type { Structure } from "./access-chain";

/**
 * Who is signed in and what they hold — the minimum the UI needs from `/me` (built in
 * data/session/get-session.ts). No flat permission list: it is scope-blind, and a button decided
 * from it would show where the backend refuses (MeController, guide §3.7).
 */
export type Session = {
  userId: string;
  displayName: string;
  superAdmin: boolean;
  /** The user's own organization; null only for a super admin who belongs to none. */
  organization: { id: string; code: string; name: string; timezone: string; baseCurrency: string } | null;
  grants: readonly Grant[];
  /**
   * The organization's location and org-unit tree, as far as this person may read it. `null` when the answer never needs it
   * (super admin, or only organization-wide grants) or it could not be read — then an unresolved check is `unknown`.
   */
  structure: Structure | null;
};

export type ScopeType = "ORGANIZATION" | "ORG_UNIT" | "LOCATION";

export type Grant = { permission: string; scopeType: ScopeType; scopeId: string };

/** Where an action happens. A location may carry its document's stamped org unit for the rare case it is not in the structure. */
export type Target =
  | { type: "ORGANIZATION"; id: string }
  | { type: "ORG_UNIT"; id: string; organizationId: string }
  | { type: "LOCATION"; id: string; organizationId: string; stampedOrgUnitId?: string | null };

/** The answer of the access check. `unknown` means "a grant we cannot rule out might cover it": offer, and let the server decide. */
export type Access = "yes" | "no" | "unknown";

/**
 * The backend's rule (AuthorizationServiceImpl + ScopeHierarchy; guide §3.2), reproduced so the UI hides exactly what would fail:
 * 1. a super admin may do everything (their `grants` are empty by design — read the flag, never the list);
 * 2. a grant of this permission at the organization, at the place itself, or at any container above it covers it;
 * 3. never sideways (a sibling), never upward (a grant at a child does not cover its parent).
 * This only hides; the backend decides (rule P1).
 */
export function access(session: Session, permission: PermissionCode, target: Target): Access {
  if (session.superAdmin) return "yes";
  const grants = session.grants.filter((g) => g.permission === permission);
  if (grants.length === 0) return "no";

  if (target.type === "ORGANIZATION") {
    return grants.some((g) => g.scopeType === "ORGANIZATION" && g.scopeId === target.id) ? "yes" : "no";
  }
  if (grants.some((g) => g.scopeType === "ORGANIZATION" && g.scopeId === target.organizationId)) return "yes";
  if (grants.some((g) => g.scopeType === target.type && g.scopeId === target.id)) return "yes";

  // Only org-unit and location grants could still cover the target through the tree — and never from below: a grant at a
  // location can not cover an org unit (a unit contains places, not the other way round).
  const treeGrants = grants.filter(
    (g) => g.scopeType === "ORG_UNIT" || (g.scopeType === "LOCATION" && target.type === "LOCATION"),
  );
  if (treeGrants.length === 0) return "no";

  const structure = session.structure?.organizationId === target.organizationId ? session.structure : null;
  if (!structure) return "unknown";
  const chain =
    target.type === "LOCATION"
      ? locationChain(structure, target.id, target.stampedOrgUnitId)
      : orgUnitChain(structure, target.id);
  if (treeGrants.some((g) => chain.nodes.has(`${g.scopeType}:${g.scopeId}`))) return "yes";
  return chain.complete ? "no" : "unknown";
}

/**
 * Whether to **offer** the action: everything except a definite no. `unknown` is offered on purpose (guide §3.7 step 5);
 * the server answers, and a 403/404 refreshes the page once (data/query/mutation.ts).
 */
export function can(session: Session, permission: PermissionCode, target: Target): boolean {
  return access(session, permission, target) !== "no";
}

/**
 * Whether the user holds `permission` somewhere in the organization — for showing a menu entry or a whole
 * section, never a button. Location and org-unit grants count when the organization is the user's own:
 * `GrantView` carries no organization id, and staff are only ever granted inside the organization they belong to.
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

/** The target of a check at one place. Pass the document's stamped org unit when it has one (a fallback only; see `Target`). */
export function locationTarget(
  organizationId: string,
  locationId: string,
  stampedOrgUnitId?: string | null,
): Target {
  return { type: "LOCATION", id: locationId, organizationId, stampedOrgUnitId };
}

// ---------------------------------------------------------------- capabilities (guide §3.3)

/** What a place can do. New strings will arrive (`PRODUCE`, `POS`…): a value outside these is still a string, never a crash. */
export type Capability = "HOLD_STOCK" | "SELL" | "RECEIVE";

/** Whether the place has the capability. Compares strings, so an unknown capability on the place is simply ignored. */
export function locationCan(location: { capabilities: readonly string[] }, capability: Capability): boolean {
  return location.capabilities.includes(capability);
}

/** What the screen does with an action: show it, show it greyed with the place's explanation, or leave it out. */
export type Offer = "enabled" | "not-set-up" | "hidden";

/**
 * Two keys (rule 18): the person must be *allowed* here and the place must be *able*. Missing permission hides the action
 * (we never say what was missing); permission without the capability shows it disabled — the fix is in Locations.
 */
export function offer(permitted: boolean, capable: boolean): Offer {
  if (!permitted) return "hidden";
  return capable ? "enabled" : "not-set-up";
}

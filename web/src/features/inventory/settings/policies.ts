import { access, canAnywhere, locationTarget, type Session, type Target } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May change stock rules somewhere: shows the Stock rules entry. */
export function canManageStockRulesAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.INVENTORY_SETTINGS_MANAGE, organizationId);
}

/**
 * `INVENTORY.SETTINGS_MANAGE` at the place's **container** (guide §3.10) — what holds it, not the place itself, because a rule
 * like "may go below zero" changes what staff there can do. Without the container (the tree could not be read) the check falls
 * back to the place and the server decides.
 */
export function canManageStockRules(
  session: Session,
  organizationId: string,
  locationId: string,
  container: Target | null,
): boolean {
  return (
    access(
      session,
      Permission.INVENTORY_SETTINGS_MANAGE,
      container ?? locationTarget(organizationId, locationId),
    ) !== "no"
  );
}

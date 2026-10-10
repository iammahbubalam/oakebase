import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Batches belong to a product, not a warehouse: the backend checks `INVENTORY.READ` at the organization (`BatchService`). */
export function canReadBatches(session: Session, organizationId: string): boolean {
  return can(session, Permission.INVENTORY_READ, { type: "ORGANIZATION", id: organizationId });
}

/** Creating, blocking and activating batches needs `INVENTORY.ADJUST` at the organization. */
export function canManageBatches(session: Session, organizationId: string): boolean {
  return can(session, Permission.INVENTORY_ADJUST, { type: "ORGANIZATION", id: organizationId });
}

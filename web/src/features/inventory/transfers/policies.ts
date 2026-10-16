import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May take part in transfers somewhere (asking for, sending or receiving stock) — the menu entry and the list. */
export function canUseTransfersAnywhere(session: Session, organizationId: string): boolean {
  return (
    canAnywhere(session, Permission.INVENTORY_TRANSFER_REQUEST, organizationId) ||
    canAnywhere(session, Permission.INVENTORY_TRANSFER_DISPATCH, organizationId) ||
    canAnywhere(session, Permission.INVENTORY_TRANSFER_RECEIVE, organizationId)
  );
}

/** Ask for stock to be sent here (and withdraw the request): `TRANSFER_REQUEST` at the place that receives. */
export function canRequestInto(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.INVENTORY_TRANSFER_REQUEST, locationTarget(organizationId, locationId));
}

/** Send stock out of here, or refuse a request for it: `TRANSFER_DISPATCH` at the place that sends. */
export function canSendFrom(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.INVENTORY_TRANSFER_DISPATCH, locationTarget(organizationId, locationId));
}

/** Confirm what arrived: `TRANSFER_RECEIVE` at the place that receives. */
export function canReceiveAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.INVENTORY_TRANSFER_RECEIVE, locationTarget(organizationId, locationId));
}

/** May open the new-transfer form: ask for stock somewhere, or send from somewhere. */
export function canOpenTransferAnywhere(session: Session, organizationId: string): boolean {
  return (
    canAnywhere(session, Permission.INVENTORY_TRANSFER_REQUEST, organizationId) ||
    canAnywhere(session, Permission.INVENTORY_TRANSFER_DISPATCH, organizationId)
  );
}

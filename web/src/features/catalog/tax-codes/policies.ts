import { canAnywhere, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Create and edit tax codes: `CATALOG.TAX_CODE_MANAGE` (global). */
export function canManageTaxCodes(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.CATALOG_TAX_CODE_MANAGE, organizationId);
}

import type { LocationChoice } from "@/components/patterns/location-options";
import type { Session } from "@/domain/access";
import type { OrgUnitView } from "@/data/session/structure";
import { toOrgUnitRows, type OrgUnitRow } from "./mappers";
import {
  canCreateOrgUnitAnywhere,
  canManageOrgUnit,
  canPlaceOrgUnitAtTop,
  canPlaceUnderOrgUnit,
} from "./policies";

export type ManagedOrgUnit = OrgUnitRow & { canManage: boolean };

export type OrgUnitFormContext = {
  organizationId: string;
  /** Units a unit can be put under (the person may manage there), in tree order. */
  parents: LocationChoice[];
  canTopLevel: boolean;
};

export type OrgUnitsScreen = { rows: ManagedOrgUnit[]; form: OrgUnitFormContext; canCreate: boolean };

/** The Org units screen (pure): rows in tree order with per-row authority, and the choices the form offers. */
export function buildOrgUnitsScreen(
  session: Session,
  organizationId: string,
  views: readonly OrgUnitView[],
): OrgUnitsScreen {
  const rows = toOrgUnitRows(views).map<ManagedOrgUnit>((row) => ({
    ...row,
    canManage: canManageOrgUnit(session, organizationId, { parentOrgUnitId: row.parentOrgUnitId }),
  }));
  return {
    rows,
    canCreate: canCreateOrgUnitAnywhere(session, organizationId),
    form: {
      organizationId,
      parents: rows
        .filter((row) => row.status === "ACTIVE" && canPlaceUnderOrgUnit(session, organizationId, row.id))
        .map((row) => ({ id: row.id, label: row.label, depth: row.depth })),
      canTopLevel: canPlaceOrgUnitAtTop(session, organizationId),
    },
  };
}

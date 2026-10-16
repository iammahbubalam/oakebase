import type { LocationChoice } from "@/components/patterns/location-options";
import type { Session } from "@/domain/access";
import type { LocationView, OrgUnitView } from "@/data/session/structure";
import type { LocationTypeRow } from "../location-types/mappers";
import { toOrgUnitOptions } from "../org-units/mappers";
import {
  canCreateLocationAnywhere,
  canEditBasics,
  canManageStructure,
  canPlaceAtTop,
  canPlaceInside,
  canPlaceUnderUnit,
} from "./policies";
import { toLocationRows, type LocationRow } from "./mappers";

/** A row plus what *this person* may do with it — decided on the server, so the browser only gets booleans. */
export type ManagedLocation = LocationRow & {
  /** The type's name as the business wrote it (display only — nothing keys on it). */
  typeName: string | null;
  canEditBasics: boolean;
  canManageStructure: boolean;
};

/** Everything a create/edit form needs besides the row being edited. */
export type LocationFormContext = {
  organizationId: string;
  /** Types a place can have (active only), with the switches a new place of that type starts with. */
  types: { id: string; code: string; name: string; capabilities: readonly string[] }[];
  /** Places a place can be put inside (the person may manage them), in tree order. */
  parents: LocationChoice[];
  /** Org units a place can be put under (the person may manage them), in tree order. */
  orgUnits: LocationChoice[];
  /** Whether a place can be created at the top, inside nothing. */
  canTopLevel: boolean;
};

export type LocationsScreen = {
  rows: ManagedLocation[];
  form: LocationFormContext;
  canCreate: boolean;
};

/**
 * The Locations screen from the three lists (pure): rows in tree order with per-row authority, and the choices the forms offer.
 * Authority follows guide §3.10 — structural changes need the manage permission at the **container**, and on a move at the
 * destination too — so the destination lists (`parents`, `orgUnits`, `canTopLevel`) hold only what the person may manage.
 */
export function buildLocationsScreen(
  session: Session,
  organizationId: string,
  data: {
    locations: readonly LocationView[];
    orgUnits: readonly OrgUnitView[];
    types: readonly LocationTypeRow[];
  },
): LocationsScreen {
  const typeNames = new Map(data.types.map((t) => [t.id, t.name]));
  const rows = toLocationRows(data.locations, data.orgUnits).map<ManagedLocation>((row) => ({
    ...row,
    typeName: (row.typeId && typeNames.get(row.typeId)) || row.typeCode,
    // The system "In transit" place can never be edited by anyone.
    canEditBasics: !row.system && canEditBasics(session, organizationId, row.id),
    canManageStructure: !row.system && canManageStructure(session, organizationId, row),
  }));
  const active = rows.filter((row) => row.status === "ACTIVE" && !row.system);
  return {
    rows,
    canCreate: canCreateLocationAnywhere(session, organizationId),
    form: {
      organizationId,
      types: data.types
        .filter((t) => t.status === "ACTIVE")
        .map((t) => ({ id: t.id, code: t.code, name: t.name, capabilities: t.capabilities })),
      parents: active
        .filter((row) => canPlaceInside(session, organizationId, row.id))
        .map((row) => ({ id: row.id, label: row.label, depth: row.depth })),
      orgUnits: toOrgUnitOptions(data.orgUnits)
        .filter((u) => u.status === "ACTIVE" && canPlaceUnderUnit(session, organizationId, u.id))
        .map((u) => ({ id: u.id, label: u.label, depth: u.depth })),
      canTopLevel: canPlaceAtTop(session, organizationId),
    },
  };
}

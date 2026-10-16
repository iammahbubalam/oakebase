import type { Session } from "@/domain/access";
import type { LocationOption } from "@/features/organization/server";
import { containerTarget } from "@/features/organization/server";
import type { StockLocation } from "../locations/mappers";
import { canManageStockRules } from "./policies";

export type StockRulesRow = {
  id: string;
  code: string;
  name: string;
  /** Indent level in the places tree (0 when the tree could not be read). */
  depth: number;
  canManage: boolean;
};

/**
 * The places that hold stock, in tree order where the tree is known, each with whether *this person* may change its rules.
 * The rows come from the stock picker (exactly the places that hold stock); the tree only orders them and tells who contains them.
 */
export function buildStockRulesRows(
  session: Session,
  organizationId: string,
  places: readonly StockLocation[],
  tree: readonly LocationOption[],
): StockRulesRow[] {
  const byId = new Map(tree.map((option, index) => [option.id, { option, index }]));
  return places
    .map((place) => {
      const known = byId.get(place.id);
      const container = known
        ? containerTarget(organizationId, {
            parentLocationId: known.option.parentLocationId,
            orgUnitId: known.option.orgUnitId,
          })
        : null;
      return {
        order: known?.index ?? Number.MAX_SAFE_INTEGER,
        row: {
          id: place.id,
          code: place.code,
          name: place.name,
          depth: known?.option.depth ?? 0,
          canManage: canManageStockRules(session, organizationId, place.id, container),
        },
      };
    })
    .sort((a, b) => a.order - b.order || a.row.name.localeCompare(b.row.name))
    .map((entry) => entry.row);
}

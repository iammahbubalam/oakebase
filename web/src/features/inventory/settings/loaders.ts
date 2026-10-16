import "server-only";
import type { Session } from "@/domain/access";
import { loadLocationOptions } from "@/features/organization/server";
import { loadStockLocations } from "../locations/loaders";
import { buildStockRulesRows, type StockRulesRow } from "./screen";

/** The Stock rules screen: the places that hold stock, with what this person may change. A tree that cannot be read only costs ordering. */
export async function loadStockRulesScreen(
  session: Session,
  organizationId: string,
): Promise<StockRulesRow[]> {
  const [places, tree] = await Promise.all([
    loadStockLocations(organizationId),
    loadLocationOptions(organizationId).catch(() => []),
  ]);
  return buildStockRulesRows(session, organizationId, places, tree);
}

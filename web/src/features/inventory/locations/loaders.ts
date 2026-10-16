import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import type { Session } from "@/domain/access";
import { canReadInventoryAt } from "../stock/policies";
import { sortStockLocations, toStockLocation, type StockLocation } from "./mappers";

/** Every place that can hold stock and that this person may know about (`GET /inventory/locations`). */
export async function loadStockLocations(organizationId: string): Promise<StockLocation[]> {
  const views = await unwrap(
    serverApi.GET("/api/v1/inventory/locations", { params: { query: { organizationId } } }),
  );
  return sortStockLocations(views.map(toStockLocation));
}

/**
 * The places this person may read stock at — what Stock, Movements and Reservations offer. A person who may only *request* transfers
 * sees more places in the picker than they may read, so each is checked at its own location.
 */
export async function loadReadableStockLocations(
  session: Session,
  organizationId: string,
): Promise<StockLocation[]> {
  const all = await loadStockLocations(organizationId);
  return all.filter((place) => canReadInventoryAt(session, organizationId, place.id));
}

import type { components } from "@/generated/schema";

export type LocationOptionView = components["schemas"]["LocationOptionView"];

/**
 * A place that holds stock, as the inventory screens and the transfer form offer it — from `GET /inventory/locations`
 * (active `HOLD_STOCK` places the caller may see; a person who may request transfers sees every holder, since choosing where
 * to ask is the job — guide §3.8). The `typeCode` is the business's own word and is displayed only.
 */
export type StockLocation = {
  id: string;
  code: string;
  name: string;
  /** `Name (CODE)`. */
  label: string;
  typeCode: string | null;
};

export function toStockLocation(view: LocationOptionView): StockLocation {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    label: `${view.name} (${view.code})`,
    typeCode: view.typeCode,
  };
}

export function sortStockLocations(places: readonly StockLocation[]): StockLocation[] {
  return [...places].sort((a, b) => a.name.localeCompare(b.name));
}

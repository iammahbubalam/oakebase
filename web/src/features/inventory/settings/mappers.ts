import type { components } from "@/generated/schema";

export type StockRules = components["schemas"]["LocationSettingView"];

/** What the dialog shows and saves for one place: the version is the one read, sent back as `If-Match` (`0` = never saved). */
export type StockRulesValue = { allowNegativeStock: boolean; version: number };

export function toStockRules(view: StockRules): StockRulesValue {
  return { allowNegativeStock: view.allowNegativeStock, version: view.version };
}

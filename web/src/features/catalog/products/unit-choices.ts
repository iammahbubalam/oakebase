export type Unit = { id: string; code: string };
export type UnitChoice = { id: string; code: string; isBase: boolean };

type Conversion = { fromUomId: string; toUomId: string };

/**
 * The units a document line may use for a product: its base unit first, then every unit it has a conversion to or
 * from the base unit (the backend's conversions work in either direction — `PRODUCT.CONVERSION_NOT_DEFINED` otherwise).
 * A conversion between two non-base units is not offered: the backend would convert through the base unit, but a
 * price and a stock count are per base unit and a line should say which unit it means. Unknown unit ids (a unit that
 * was archived) are left out rather than shown as an id.
 */
export function unitChoices(
  baseUomId: string,
  conversions: readonly Conversion[],
  units: readonly Unit[],
): UnitChoice[] {
  const code = new Map(units.map((u) => [u.id, u.code]));
  const others = new Set<string>();
  for (const c of conversions) {
    if (c.toUomId === baseUomId && c.fromUomId !== baseUomId) others.add(c.fromUomId);
    if (c.fromUomId === baseUomId && c.toUomId !== baseUomId) others.add(c.toUomId);
  }
  const choices: UnitChoice[] = [];
  const baseCode = code.get(baseUomId);
  if (baseCode) choices.push({ id: baseUomId, code: baseCode, isBase: true });
  for (const id of [...others].sort((a, b) => (code.get(a) ?? "").localeCompare(code.get(b) ?? ""))) {
    const c = code.get(id);
    if (c) choices.push({ id, code: c, isBase: false });
  }
  return choices;
}

/**
 * Base-unit codes by product id, for the screens that show a document's lines. The backend keeps every line
 * quantity (and the cost/price of a follow-up document) in the product's base unit, whatever unit the order was
 * entered in; a line's own `uomCode` is the unit it was *entered* in. So a quantity is labelled with the base unit
 * from here, and with nothing when it is unknown (the user may not read the product) — never with the entered unit.
 */
export type BaseUnitCodes = Readonly<Record<string, string>>;

/** The base-unit code of a product, or "" when unknown. */
export function baseUnitCode(codes: BaseUnitCodes, productId: string): string {
  return codes[productId] ?? "";
}

/** A loaded document together with the base-unit codes of its products. */
export type WithBaseUnits<T> = T & { baseUnits: BaseUnitCodes };

/** The base-unit codes of a document's lines, from the lines themselves (the backend sends `baseUomCode` beside every quantity). */
export function baseUnitCodesOf(lines: readonly { productId: string; baseUomCode: string }[]): BaseUnitCodes {
  return Object.fromEntries(lines.map((line) => [line.productId, line.baseUomCode]));
}

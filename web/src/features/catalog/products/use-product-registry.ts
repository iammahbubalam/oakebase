import { useMemo, useRef } from "react";
import type { ProductPick } from "./pick";

/**
 * The products a form has met: those it started with (a prefilled line) and every one chosen on a picker since. A document
 * line needs its product's base unit and batch flag long after the search that found it is gone, and a form never loads the
 * whole catalog to look it up — so the picker hands the chosen product over and the form keeps it here.
 */
export type ProductRegistry = {
  get: (id: string) => ProductPick | undefined;
  remember: (product: ProductPick | undefined) => void;
};

export function useProductRegistry(initial: readonly ProductPick[] = []): ProductRegistry {
  const known = useRef(new Map(initial.map((p) => [p.id, p])));
  return useMemo(
    () => ({
      get: (id) => known.current.get(id),
      remember: (product) => {
        if (product) known.current.set(product.id, product);
      },
    }),
    [],
  );
}

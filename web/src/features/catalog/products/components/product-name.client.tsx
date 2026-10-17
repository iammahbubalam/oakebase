"use client"; // reads the product's name in the browser, once per product

import { useQuery } from "@tanstack/react-query";
import { api, unwrap } from "@/data/api/browser";
import { productsKeys } from "../keys";

/**
 * A product's `CODE — Name`, for a row that only knows the product's id (a reservation). One read per distinct product,
 * shared by every row that names it and kept for a few minutes; while it loads the row shows an ellipsis, and a product
 * the person may not read shows a dash — never an id.
 */
export function ProductName({ organizationId, productId }: { organizationId: string; productId: string }) {
  const product = useQuery({
    queryKey: productsKeys.name(organizationId, productId),
    queryFn: () => unwrap(api.GET("/api/v1/products/{id}", { params: { path: { id: productId } } })),
    staleTime: 5 * 60_000,
  });
  if (product.data) return <>{`${product.data.code} — ${product.data.name}`}</>;
  if (product.isError) return <>—</>;
  return <span className="text-muted-foreground">…</span>;
}

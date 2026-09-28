import "server-only";
import { ApiError, isApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetched } from "@/data/query/hydrate";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { productsKeys } from "./keys";
import {
  toLookups,
  toProductDetail,
  toProductRow,
  type ProductLookups,
  type ProductRow,
  type ProductView,
  toConversionRow,
  type PriceShown,
} from "./mappers";
import { loadProductReferences } from "./reference";
import type { ProductFilters } from "./schemas";

/** One page of products for the list, server-side, already mapped to rows. */
export async function loadProductsPage(
  organizationId: string,
  filters: ProductFilters,
  lookups: ProductLookups,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<ProductRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/products", { params: { query: { organizationId, q: filters.q, cursor, limit } } }),
  );
  return { items: page.items.map((p) => toProductRow(p, lookups)), nextCursor: page.nextCursor };
}

/**
 * Everything the products list needs on first render: unit and category names, then page 1
 * prefetched into the cache under the list's key (no browser request for it).
 */
export async function loadProductsScreen(organizationId: string, filters: ProductFilters) {
  const lookups = toLookups(await loadProductReferences(organizationId));
  const state = await prefetched((client) =>
    prefetchCursorList(client, productsKeys.list(organizationId, filters), (cursor, limit) =>
      loadProductsPage(organizationId, filters, lookups, cursor, limit),
    ),
  );
  return { state, lookups };
}

/**
 * One product for the detail page: the product, its variants, its unit conversions and the
 * reference lists in parallel (and its price when the user may read prices), then its parent if it
 * has one. A product of another organization is "not found" here too — the URL's organization is
 * the one the user is working in (rule F5).
 */
export async function loadProductDetail(organizationId: string, id: string, options: { withPrice: boolean }) {
  const [view, variants, conversions, references, price] = await Promise.all([
    unwrap(serverApi.GET("/api/v1/products/{id}", { params: { path: { id } } })),
    unwrap(serverApi.GET("/api/v1/products/{id}/variants", { params: { path: { id } } })),
    unwrap(
      serverApi.GET("/api/v1/products/{productId}/conversions", { params: { path: { productId: id } } }),
    ),
    loadProductReferences(organizationId),
    options.withPrice ? loadPrice(organizationId, id) : Promise.resolve(null),
  ]);
  if (view.organizationId !== organizationId) throw notFound();
  const parent: ProductView | null = view.parentProductId
    ? await unwrap(serverApi.GET("/api/v1/products/{id}", { params: { path: { id: view.parentProductId } } }))
    : null;
  return {
    product: toProductDetail(view, references, parent, variants),
    conversions: conversions.map((c) => toConversionRow(c, references.units)),
    price,
    units: references.units,
    baseUomId: view.baseUomId,
  };
}

/** The current selling price, or `null` when none is set yet (`PRODUCT.PRICE_NOT_FOUND` is not an error here). */
async function loadPrice(organizationId: string, productId: string): Promise<PriceShown | null> {
  try {
    const price = await unwrap(
      serverApi.GET("/api/v1/products/{productId}/price", {
        params: { path: { productId }, query: { organizationId } },
      }),
    );
    return { amount: price.price, version: price.version };
  } catch (error) {
    if (isApiError(error) && error.code === "PRODUCT.PRICE_NOT_FOUND") return null;
    throw error;
  }
}

/** What the create form offers in its selects. */
export async function loadProductFormOptions(organizationId: string) {
  return loadProductReferences(organizationId);
}

/** The product to edit, as the form's defaults, plus what the PUT must carry over unchanged. */
export async function loadProductForEdit(organizationId: string, id: string) {
  const [view, options] = await Promise.all([
    unwrap(serverApi.GET("/api/v1/products/{id}", { params: { path: { id } } })),
    loadProductReferences(organizationId),
  ]);
  if (view.organizationId !== organizationId) throw notFound();
  return { view, options };
}

const notFound = () => new ApiError(404, { code: "PRODUCT.NOT_FOUND", message: "Product not found" });

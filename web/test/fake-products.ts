/**
 * A stand-in for the backend's product search, for component tests of forms that pick a product.
 * `fakeProductsGet` answers `GET /api/v1/products` (`?q=`: code starts with it, or name contains it) as the real endpoint is
 * specified; any other path → `undefined`, so a test's own mock handles it.
 */
export const FAKE_PRODUCTS = [
  { id: "p-1", code: "MILK-1L", name: "Milk 1 L", baseUomId: "u-l", batchTracked: true, status: "ACTIVE" },
  {
    id: "p-2",
    code: "GHEE-500",
    name: "Ghee 500 g",
    baseUomId: "u-pcs",
    batchTracked: false,
    status: "ACTIVE",
  },
  { id: "p-3", code: "SALT-1", name: "Salt 1 kg", baseUomId: "u-kg", batchTracked: false, status: "ACTIVE" },
  {
    id: "p-4",
    code: "TEA-250",
    name: "Tea 250 g",
    baseUomId: "u-pack",
    batchTracked: false,
    status: "ACTIVE",
  },
  { id: "p-5", code: "RICE-5", name: "Rice 5 kg", baseUomId: "u-bag", batchTracked: false, status: "ACTIVE" },
];

export function fakeProductsGet(path: unknown, init: unknown) {
  if (path !== "/api/v1/products") return undefined;
  const q = (init as { params?: { query?: { q?: string } } })?.params?.query?.q?.toLowerCase();
  const items = FAKE_PRODUCTS.filter(
    (p) => !q || p.code.toLowerCase().startsWith(q) || p.name.toLowerCase().includes(q),
  );
  return { data: { items, nextCursor: null }, response: new Response(null, { status: 200 }) };
}

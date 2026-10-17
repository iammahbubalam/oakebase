/**
 * A stand-in for the backend's supplier search, for component tests of forms that pick a supplier.
 * `fakeSuppliersGet` answers `GET /api/v1/suppliers` (`?q=`: code starts with it, or name contains it) as the real
 * endpoint is specified; any other path → `undefined`, so a test's own mock handles it.
 */
export const FAKE_SUPPLIERS = [
  { id: "s-1", code: "SYL-1", name: "Sylhet Tea Estates", status: "ACTIVE" },
  { id: "s-2", code: "DIN-1", name: "Dinajpur Rice Traders", status: "ACTIVE" },
  { id: "s-3", code: "FRM-1", name: "Farmer Cart", status: "ACTIVE" },
  { id: "s-4", code: "VIL-1", name: "Village Dairy", status: "ACTIVE" },
];

export function fakeSuppliersGet(path: unknown, init: unknown) {
  if (path !== "/api/v1/suppliers") return undefined;
  const q = (init as { params?: { query?: { q?: string } } })?.params?.query?.q?.toLowerCase();
  const items = FAKE_SUPPLIERS.filter(
    (s) => !q || s.code.toLowerCase().startsWith(q) || s.name.toLowerCase().includes(q),
  );
  return { data: { items, nextCursor: null }, response: new Response(null, { status: 200 }) };
}

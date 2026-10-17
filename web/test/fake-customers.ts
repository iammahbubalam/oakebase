/**
 * A stand-in for the backend's customer search and phone lookup, for component tests of forms that pick a customer.
 * `fakeCustomersGet` answers `GET /api/v1/customers` (`?q=`: code starts with it, or name contains it) and
 * `GET /api/v1/customers/lookup` (`?phone=`) exactly as the real endpoints are specified; any other path → `undefined`,
 * so a test's own mock handles it.
 */
export const FAKE_CUSTOMERS = [
  { id: "c-1", code: "SHOP-1", name: "Banani Mini Mart", phone: "01711000102", status: "ACTIVE" },
  { id: "c-2", code: "HOTEL-1", name: "Seagull Hotel", phone: null, status: "ACTIVE" },
];

const answer = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });

export function fakeCustomersGet(path: unknown, init: unknown) {
  const query = (init as { params?: { query?: { q?: string; phone?: string } } })?.params?.query ?? {};
  if (path === "/api/v1/customers") {
    const q = query.q?.toLowerCase();
    const items = FAKE_CUSTOMERS.filter(
      (c) => !q || c.code.toLowerCase().startsWith(q) || c.name.toLowerCase().includes(q),
    );
    return answer({ items, nextCursor: null });
  }
  if (path === "/api/v1/customers/lookup") {
    const found = FAKE_CUSTOMERS.find((c) => c.phone === query.phone);
    return found
      ? answer(found)
      : {
          error: { code: "CUSTOMER.NOT_FOUND", message: "none", correlationId: "c" },
          response: new Response(null, { status: 404 }),
        };
  }
  return undefined;
}

/** What the form shows once a customer is chosen: `Name (CODE)`. */
export const customerLabel = (code: string) => {
  const c = FAKE_CUSTOMERS.find((x) => x.code === code)!;
  return `${c.name} (${c.code})`;
};

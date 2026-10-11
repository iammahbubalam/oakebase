import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { allPages } from "@/data/api/all-pages";
import { splitTemplates } from "./mappers";

/** A customer's standing orders: the live one (active or paused) and the archived history. A customer has only a handful. */
export async function loadCustomerTemplates(organizationId: string, customerId: string) {
  const templates = await allPages((cursor) =>
    serverApi.GET("/api/v1/recurring-order-templates", {
      params: { query: { organizationId, customerId, cursor, limit: 50 } },
    }),
  );
  return splitTemplates(templates);
}

/** What is due on a date (a business date `YYYY-MM-DD`), with the draft order when one was already prepared. */
export async function loadDueDeliveriesOn(organizationId: string, date: string) {
  return unwrap(
    serverApi.GET("/api/v1/recurring-order-templates/due", { params: { query: { organizationId, date } } }),
  );
}

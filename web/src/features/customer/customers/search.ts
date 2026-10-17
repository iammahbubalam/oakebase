import type { PickerOption } from "@/components/patterns/option-picker.client";
import type { SearchFn } from "@/components/patterns/search-picker.client";
import { api, unwrap } from "@/data/api/browser";
import { isApiError } from "@/data/api/errors";
import { customersKeys } from "./keys";
import { normalizePhone } from "./phone";
import { toCustomerOption } from "./mappers";

/** How many customers one search offers. Typing narrows the rest. */
export const CUSTOMER_SEARCH_LIMIT = 20;

/** The cache key of a customer picker's searches. */
export const customerSearchKey = (organizationId: string, activeOnly: boolean) =>
  customersKeys.search(organizationId, activeOnly);

/**
 * The search a customer picker runs: the backend's `?q=` (code starts with it, or name contains it), a few rows at a
 * time — and when the text is a phone number (6–15 digits, however it is written), also the backend's exact phone
 * lookup, which `q` does not cover, so the counter can still type a number. A form offers only active customers;
 * a filter offers every one (a ledger must find a customer archived since).
 */
export function searchCustomers(
  organizationId: string,
  { activeOnly }: { activeOnly: boolean },
): SearchFn<PickerOption> {
  return async (text, signal) => {
    const phone = normalizePhone(text);
    const [page, byPhone] = await Promise.all([
      unwrap(
        api.GET("/api/v1/customers", {
          params: { query: { organizationId, q: text || undefined, limit: CUSTOMER_SEARCH_LIMIT } },
          signal,
        }),
      ),
      phone
        ? unwrap(
            api.GET("/api/v1/customers/lookup", { params: { query: { organizationId, phone } }, signal }),
          ).catch((error: unknown) => {
            if (isApiError(error) && error.category === "not_found") return null; // no customer has that number
            throw error;
          })
        : Promise.resolve(null),
    ]);
    const found = page.items.filter((c) => c.id !== byPhone?.id);
    const options = (activeOnly ? found.filter((c) => c.status === "ACTIVE") : found).map(toCustomerOption);
    if (!byPhone || (activeOnly && byPhone.status !== "ACTIVE")) return options;
    // The number as typed also selects this customer, as it did when the counter typed a phone into the box.
    const option = toCustomerOption(byPhone);
    return [{ ...option, keys: [...(option.keys ?? []), text.trim()] }, ...options];
  };
}

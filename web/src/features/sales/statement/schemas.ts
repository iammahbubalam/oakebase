import { dateParam } from "@/lib/url/filter-fields";

/** The URL parameters of a customer statement (rule D4): a date range; a malformed value reads as "not set". */
export const CUSTOMER_STATEMENT_FILTERS = {
  from: dateParam(),
  to: dateParam(),
};

export type CustomerStatementFilters = { from?: string; to?: string };

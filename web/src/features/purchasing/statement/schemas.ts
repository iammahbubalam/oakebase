import { dateParam } from "@/lib/url/filter-fields";

/** The URL parameters of a supplier statement (rule D4): a date range; a malformed value reads as "not set". */
export const STATEMENT_FILTERS = {
  from: dateParam(),
  to: dateParam(),
};

export type StatementFilters = { from?: string; to?: string };

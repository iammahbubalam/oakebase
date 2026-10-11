import { dateParam, idParam } from "@/lib/url/filter-fields";

/** The URL parameters of the trial balance (rule D4). */
export const TRIAL_BALANCE_FILTERS = { fiscalYearId: idParam(), asOf: dateParam() };
export type TrialBalanceFilters = { fiscalYearId?: string; asOf?: string };

import { dateParam, idParam } from "@/lib/url/filter-fields";

/** The URL parameters of the demand screen (rule D4). A malformed value reads as "not set": the day then defaults to tomorrow. */
export const DEMAND_FILTERS = {
  date: dateParam(),
  locationId: idParam(),
  orgUnitId: idParam(),
};

export type DemandFilters = { date?: string; locationId?: string; orgUnitId?: string };

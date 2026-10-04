import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

export type OrganizationView = components["schemas"]["OrganizationView"];

/** The company details as the page shows and the edit dialog starts from. */
export type CompanyDetails = {
  id: string;
  code: string;
  name: string;
  legalName: string | null;
  bin: string | null;
  baseCurrency: string;
  fiscalYearStartMonth: number;
  timezone: string;
  status: LifecycleStatus;
  version: number;
};

export function toCompanyDetails(view: OrganizationView): CompanyDetails {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    legalName: view.legalName,
    bin: view.bin,
    baseCurrency: view.baseCurrency,
    fiscalYearStartMonth: view.fiscalYearStartMonth,
    timezone: view.timezone,
    status: view.status,
    version: view.version,
  };
}

export const MONTHS = [
  "January",
  "February",
  "March",
  "April",
  "May",
  "June",
  "July",
  "August",
  "September",
  "October",
  "November",
  "December",
] as const;

/** `7` → `July` — Bangladesh's fiscal year starts in July (the backend's default). */
export function monthName(month: number): string {
  return MONTHS[month - 1] ?? String(month);
}

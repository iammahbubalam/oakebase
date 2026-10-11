import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { endOfDayInstant } from "@/domain/datetime";
import { movedRows } from "./mappers";

/**
 * The trial balance of a fiscal year, optionally up to the end of a day (`asOf`, a business date read in the
 * organization's timezone). Accounts that did not move are left out.
 */
export async function loadTrialBalance(
  organizationId: string,
  fiscalYearId: string,
  asOf: string | undefined,
  timeZone: string | null,
) {
  const rows = await unwrap(
    serverApi.GET("/api/v1/ledger/trial-balance", {
      params: {
        query: { organizationId, fiscalYearId, asOf: asOf ? endOfDayInstant(asOf, timeZone) : undefined },
      },
    }),
  );
  return movedRows(rows);
}

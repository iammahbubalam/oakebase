import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { sortYears } from "./mappers";

/** Every fiscal year with its periods, newest year first (a company has a handful). */
export async function loadFiscalYears(organizationId: string) {
  const years = await unwrap(
    serverApi.GET("/api/v1/fiscal-years", { params: { query: { organizationId } } }),
  );
  return sortYears(years);
}

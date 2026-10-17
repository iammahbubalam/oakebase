import "server-only";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { toAccountRows } from "./mappers";

/** The whole chart (a few dozen to a few hundred accounts), as a tree in reading order. `status` narrows it. */
export async function loadAccounts(organizationId: string, status?: "ACTIVE" | "ARCHIVED") {
  const accounts = await allPages((cursor) =>
    serverApi.GET("/api/v1/accounts", { params: { query: { organizationId, status, cursor, limit: 200 } } }),
  );
  return toAccountRows(accounts);
}

/** One account. Another organization's account reads as not found (rule F5). */
export async function loadAccount(organizationId: string, id: string) {
  const view = await unwrap(serverApi.GET("/api/v1/accounts/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "ACCOUNTING.ACCOUNT_NOT_FOUND", message: "Account not found" });
  }
  return view;
}

/**
 * What the account holds, net debit positive, as of an instant (`undefined` = everything up to now). The backend answers only the
 * accounts of organizations the caller may read, so a person who may not read the books gets the usual refusal.
 */
export async function loadAccountBalance(accountId: string, asOf?: string) {
  return unwrap(
    serverApi.GET("/api/v1/ledger/accounts/{accountId}/balance", {
      params: { path: { accountId }, query: { asOf } },
    }),
  );
}

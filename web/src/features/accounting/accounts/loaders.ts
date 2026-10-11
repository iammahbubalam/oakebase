import "server-only";
import { allPages } from "@/data/api/all-pages";
import { serverApi } from "@/data/api/server";
import { toAccountRows } from "./mappers";

/** The whole chart (a few dozen to a few hundred accounts), as a tree in reading order. `status` narrows it. */
export async function loadAccounts(organizationId: string, status?: "ACTIVE" | "ARCHIVED") {
  const accounts = await allPages((cursor) =>
    serverApi.GET("/api/v1/accounts", { params: { query: { organizationId, status, cursor, limit: 200 } } }),
  );
  return toAccountRows(accounts);
}

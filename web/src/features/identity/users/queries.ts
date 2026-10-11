import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import type { UserFilters } from "./schemas";
import { toUserRow, type UserRow } from "./mappers";

export function fetchUsersPage(organizationId: string, filters: UserFilters): FetchPage<UserRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/users", {
        params: { query: { organizationId, q: filters.q, cursor, limit } },
      }),
    );
    return { items: page.items.map(toUserRow), nextCursor: page.nextCursor };
  };
}

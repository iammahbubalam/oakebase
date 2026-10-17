import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { allPages } from "@/data/api/all-pages";
import { isApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { usersKeys } from "./keys";
import type { UserFilters } from "./schemas";
import { toUserDetail, toUserRow, type UserRow } from "./mappers";

async function loadUsersPage(
  organizationId: string,
  filters: UserFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<UserRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/users", {
      params: { query: { organizationId, q: filters.q, cursor, limit } },
    }),
  );
  return { items: page.items.map(toUserRow), nextCursor: page.nextCursor };
}

export async function loadUsersScreen(
  organizationId: string,
  filters: UserFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, usersKeys.list(organizationId, filters), (cursor, limit) =>
      loadUsersPage(organizationId, filters, cursor, limit),
    ),
  );
}

/**
 * A person's display name by id, or `null` when they cannot be found or may not be read. For labels ("Recorded by …"): unlike
 * `attempt()` it never turns the page into a "not found" page because a name is missing.
 */
export async function loadUserName(organizationId: string, id: string): Promise<string | null> {
  try {
    return (await loadUser(organizationId, id)).displayName;
  } catch (error) {
    if (isApiError(error) && (error.category === "not_found" || error.category === "forbidden")) return null;
    throw error;
  }
}

export async function loadUser(organizationId: string, id: string): Promise<UserRow> {
  const view = await unwrap(
    serverApi.GET("/api/v1/users/{id}", {
      params: { path: { id }, query: { organizationId } },
    }),
  );
  return toUserDetail(view);
}

/** Every user as a filter offers them (an actor in the audit log), read whole: a company has a few dozen. */
export async function loadUserFilterOptions(
  organizationId: string,
): Promise<{ id: string; label: string }[]> {
  const users = await allPages((cursor) =>
    serverApi.GET("/api/v1/users", { params: { query: { organizationId, cursor, limit: 200 } } }),
  );
  return users
    .map((u) => ({ id: u.id, label: `${u.displayName} (${u.username})` }))
    .sort((a, b) => a.label.localeCompare(b.label));
}

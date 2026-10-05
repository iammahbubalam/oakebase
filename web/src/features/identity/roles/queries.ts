import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toAssignmentRow, toRoleRow, type AssignmentRow, type RoleRow } from "./mappers";

export function fetchRolesPage(organizationId: string): FetchPage<RoleRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/roles", {
        params: { query: { organizationId, cursor, limit } },
      }),
    );
    return {
      items: page.items.map(toRoleRow),
      nextCursor: page.nextCursor,
    };
  };
}

export async function fetchUserAssignments(
  organizationId: string,
  accountId: string,
): Promise<AssignmentRow[]> {
  const assignments = await unwrap(
    api.GET("/api/v1/users/{accountId}/roles", {
      params: { path: { accountId }, query: { organizationId } },
    }),
  );
  return assignments.map(toAssignmentRow);
}

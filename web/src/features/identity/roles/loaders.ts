import "server-only";
import { allPages } from "@/data/api/all-pages";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { rolesKeys } from "./keys";
import {
  toAssignmentRow,
  toRoleDetail,
  toRoleRow,
  type AssignmentRow,
  type RoleDetail,
  type RoleRow,
} from "./mappers";

async function loadRolesPage(
  organizationId: string,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<RoleRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/roles", {
      params: { query: { organizationId, cursor, limit } },
    }),
  );
  return { items: page.items.map(toRoleRow), nextCursor: page.nextCursor };
}

export async function loadRolesScreen(organizationId: string): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, rolesKeys.list(organizationId), (cursor, limit) =>
      loadRolesPage(organizationId, cursor, limit),
    ),
  );
}

export async function loadRole(organizationId: string, id: string): Promise<RoleDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/roles/{id}", {
      params: { path: { id }, query: { organizationId } },
    }),
  );
  return toRoleDetail(view);
}

export async function loadActiveRoles(organizationId: string): Promise<RoleRow[]> {
  const roles = await allPages((cursor) =>
    serverApi.GET("/api/v1/roles", { params: { query: { organizationId, cursor, limit: 200 } } }),
  );
  return roles
    .filter((r) => r.status === "ACTIVE")
    .map(toRoleRow)
    .sort((a, b) => a.name.localeCompare(b.name));
}

export async function loadUserAssignments(
  organizationId: string,
  accountId: string,
): Promise<AssignmentRow[]> {
  const assignments = await unwrap(
    serverApi.GET("/api/v1/users/{accountId}/roles", {
      params: { path: { accountId }, query: { organizationId } },
    }),
  );
  return assignments.map(toAssignmentRow);
}

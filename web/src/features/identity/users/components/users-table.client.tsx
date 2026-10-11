"use client"; // users table subscribes to cursor pagination and handles client-side load more

import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { fetchUsersPage } from "../queries";
import { usersKeys } from "../keys";
import type { UserFilters } from "../schemas";
import { USER_STATUS } from "../status";

export function UsersTable({
  organizationId,
  orgSlug,
  timeZone,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string;
  filters: UserFilters;
}) {
  const list = useCursorList(
    usersKeys.list(organizationId, filters),
    fetchUsersPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title={filters.q ? "No user matches that search" : "No users found"} />;
  }

  return (
    <div className="rounded-lg border">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Username</TableHead>
            <TableHead>Display name</TableHead>
            <TableHead className="w-32">Status</TableHead>
            <TableHead className="w-48">Last login</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {list.rows.map((row) => (
            <TableRow key={row.id}>
              <TableCell className="font-mono text-xs">
                <Link
                  href={orgPath(orgSlug, `/users/${row.id}`)}
                  className="underline-offset-4 hover:underline"
                >
                  {row.username}
                </Link>
              </TableCell>
              <TableCell className="font-medium">{row.displayName}</TableCell>
              <TableCell>
                <StatusBadge {...USER_STATUS[row.status]} />
              </TableCell>
              <TableCell className="text-muted-foreground">
                {row.lastLoginAt ? <DateTimeText instant={row.lastLoginAt} timeZone={timeZone} /> : "Never"}
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <LoadMoreFooter
        noun="users"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

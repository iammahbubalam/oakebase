"use client"; // roles table subscribes to cursor pagination and handles client-side load more

import { ErrorState } from "@/components/patterns/error-state.client";
import Link from "next/link";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Badge } from "@/components/ui/badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { rolesKeys } from "../keys";
import { fetchRolesPage } from "../queries";

export interface RolesTableProps {
  organizationId: string;
  orgSlug: string;
}

export function RolesTable({ organizationId, orgSlug }: RolesTableProps) {
  const list = useCursorList(rolesKeys.list(organizationId), fetchRolesPage(organizationId));

  if (list.error) return <ErrorState error={list.error} />;

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead className="w-36">Code</TableHead>
              <TableHead className="min-w-48">Name</TableHead>
              <TableHead>Description</TableHead>
              <TableHead className="w-32 text-center">Permissions</TableHead>
              <TableHead className="w-28 text-center">Type</TableHead>
              <TableHead className="w-28">Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {!list.isLoadingFirstPage && list.rows.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} className="h-32 text-center text-muted-foreground">
                  No roles configured. Create your first role to start granting permissions.
                </TableCell>
              </TableRow>
            ) : (
              list.rows.map((row) => (
                <TableRow key={row.id}>
                  <TableCell className="font-mono text-xs">
                    <Link
                      href={orgPath(orgSlug, `/users/roles/${row.id}`)}
                      className="font-medium text-foreground hover:underline"
                    >
                      {row.code}
                    </Link>
                  </TableCell>
                  <TableCell className="font-medium">{row.name}</TableCell>
                  <TableCell className="text-sm text-muted-foreground">{row.description ?? "—"}</TableCell>
                  <TableCell className="text-center">
                    <Badge variant="secondary">{row.permissionCount}</Badge>
                  </TableCell>
                  <TableCell className="text-center">
                    {row.systemRole ? (
                      <Badge variant="outline" className="border-primary/40 text-primary">
                        System
                      </Badge>
                    ) : (
                      <Badge variant="secondary">Custom</Badge>
                    )}
                  </TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[row.status]} />
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </div>

      <LoadMoreFooter
        noun="roles"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

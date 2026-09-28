"use client"; // the list grows with "Load more" and refreshes after edits

import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { categoriesKeys } from "../keys";
import { fetchCategoriesPage } from "../queries";
import { CategoryActions } from "./category-actions.client";

/** The categories table: page 1 from the server through the cache, more on request. */
export function CategoriesTable({
  organizationId,
  canManage,
}: {
  organizationId: string;
  canManage: boolean;
}) {
  const list = useCursorList(categoriesKeys.list(organizationId), fetchCategoriesPage(organizationId));

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return (
      <EmptyState title="No categories yet.">
        {canManage ? "Create the first one — e.g. Dairy — to group products." : null}
      </EmptyState>
    );
  }

  return (
    <div className="rounded-lg border">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead className="w-40">Code</TableHead>
            <TableHead className="w-56">Name</TableHead>
            <TableHead>Description</TableHead>
            <TableHead className="w-28">Status</TableHead>
            {canManage && <TableHead className="w-48 text-right">Actions</TableHead>}
          </TableRow>
        </TableHeader>
        <TableBody>
          {list.rows.map((row) => (
            <TableRow key={row.id}>
              <TableCell className="font-mono text-xs">{row.code}</TableCell>
              <TableCell className="font-medium">{row.name}</TableCell>
              <TableCell className="max-w-md truncate text-muted-foreground">
                {row.description ?? "—"}
              </TableCell>
              <TableCell>
                <StatusBadge {...LIFECYCLE_STATUS[row.status]} />
              </TableCell>
              {canManage && (
                <TableCell>
                  <CategoryActions organizationId={organizationId} category={row} />
                </TableCell>
              )}
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <LoadMoreFooter
        noun="categories"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

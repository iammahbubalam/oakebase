"use client"; // suppliers table subscribes to cursor pagination and handles client-side load more

import { StarIcon } from "lucide-react";
import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Badge } from "@/components/ui/badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { suppliersKeys } from "../keys";
import { SUPPLIER_KIND_LABELS } from "../mappers";
import { fetchSuppliersPage } from "../queries";
import type { SupplierFilters } from "../schemas";

export function SuppliersTable({
  organizationId,
  orgSlug,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  filters: SupplierFilters;
}) {
  const list = useCursorList(
    suppliersKeys.list(organizationId, filters),
    fetchSuppliersPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Boolean(filters.q);
    return (
      <EmptyState
        title={
          filtered
            ? "No suppliers match this search."
            : "No suppliers yet. Add your first supplier to start purchasing."
        }
      />
    );
  }

  return (
    <div className="rounded-lg border">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead className="w-36">Code</TableHead>
            <TableHead>Name</TableHead>
            <TableHead className="w-32">Kind</TableHead>
            <TableHead className="w-40">Category</TableHead>
            <TableHead className="w-32">Terms</TableHead>
            <TableHead className="w-28">Preferred</TableHead>
            <TableHead className="w-28">Status</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {list.rows.map((row) => (
            <TableRow key={row.id}>
              <TableCell className="font-mono text-xs">
                <Link
                  href={orgPath(orgSlug, `/suppliers/${row.id}`)}
                  className="underline-offset-4 hover:underline"
                >
                  {row.code}
                </Link>
              </TableCell>
              <TableCell className="font-medium">{row.name}</TableCell>
              <TableCell>{SUPPLIER_KIND_LABELS[row.supplierKind] ?? row.supplierKind}</TableCell>
              <TableCell className="text-muted-foreground">{row.category ?? "—"}</TableCell>
              <TableCell className="text-muted-foreground">
                {row.paymentTermsDays != null ? `${row.paymentTermsDays} days` : "—"}
              </TableCell>
              <TableCell>
                {row.preferred ? (
                  <Badge variant="secondary">
                    <StarIcon className="mr-1 size-3 fill-amber-500 text-amber-500" aria-hidden />
                    Preferred
                  </Badge>
                ) : (
                  <span className="text-muted-foreground">—</span>
                )}
              </TableCell>
              <TableCell>
                <StatusBadge {...LIFECYCLE_STATUS[row.status]} />
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <LoadMoreFooter
        noun="suppliers"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

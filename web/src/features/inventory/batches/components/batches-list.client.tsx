"use client"; // batches list subscribes to cursor pagination and handles inactive filter toggling

import { ErrorState } from "@/components/patterns/error-state.client";
import { useState } from "react";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { useCursorList } from "@/data/query/cursor-list";
import { batchesKeys } from "../keys";
import { BATCH_STATUS } from "../mappers";
import { fetchBatchesPage } from "../queries";
import { ToggleBatchStatusButton } from "./batch-actions.client";

export interface BatchesListProps {
  organizationId: string;
  productId: string;
  canAdjust: boolean;
}

export function BatchesList({ organizationId, productId, canAdjust }: BatchesListProps) {
  const [includeInactive, setIncludeInactive] = useState(false);

  const list = useCursorList(
    batchesKeys.list(organizationId, productId, includeInactive),
    fetchBatchesPage(productId, includeInactive),
  );

  if (list.error) return <ErrorState error={list.error} />;

  return (
    <div className="space-y-4">
      <div className="flex justify-end">
        <label className="flex cursor-pointer items-center gap-2 text-xs text-muted-foreground">
          <input
            type="checkbox"
            checked={includeInactive}
            onChange={(e) => setIncludeInactive(e.target.checked)}
            className="size-3.5 rounded border-input accent-primary"
          />
          Show inactive & blocked
        </label>
      </div>

      {!list.isLoadingFirstPage && list.rows.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          {includeInactive
            ? "No batches recorded for this product."
            : "No active batches. Check 'Show inactive' or add a new batch."}
        </p>
      ) : (
        <ul className="divide-y text-sm">
          {list.rows.map((batch) => (
            <li key={batch.id} className="flex items-center justify-between gap-4 py-3 first:pt-0 last:pb-0">
              <div className="space-y-1">
                <div className="flex items-center gap-2">
                  <span className="font-mono text-sm font-medium text-foreground">{batch.batchNo}</span>
                  <StatusBadge {...BATCH_STATUS[batch.status]} />
                </div>
                <div className="flex flex-wrap gap-x-4 gap-y-0.5 text-xs text-muted-foreground">
                  <span>
                    Mfg: <span className="text-foreground">{batch.manufacturedOn ?? "—"}</span>
                  </span>
                  <span>
                    Exp: <span className="text-foreground">{batch.expiresOn ?? "No expiry"}</span>
                  </span>
                </div>
              </div>

              {canAdjust && (
                <ToggleBatchStatusButton
                  organizationId={organizationId}
                  productId={productId}
                  batch={batch}
                />
              )}
            </li>
          ))}
        </ul>
      )}

      <LoadMoreFooter
        noun="batches"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

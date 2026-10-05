"use client"; // interaction timeline subscribes to cursor pagination and handles client-side load more

import { DateTimeText } from "@/components/patterns/datetime-text";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { Badge } from "@/components/ui/badge";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useCursorList } from "@/data/query/cursor-list";
import { customersKeys } from "../keys";
import { INTERACTION_TYPE_LABELS } from "../mappers";
import { fetchCustomerInteractionsPage } from "../queries";
import { InteractionActions, LogInteractionButton } from "./interaction-actions.client";

export interface InteractionsTimelineProps {
  organizationId: string;
  customerId: string;
  timeZone: string | null;
  canManage: boolean;
  archived: boolean;
}

export function InteractionsTimeline({
  organizationId,
  customerId,
  timeZone,
  canManage,
  archived,
}: InteractionsTimelineProps) {
  const list = useCursorList(
    customersKeys.interactions(organizationId, customerId),
    fetchCustomerInteractionsPage(customerId),
  );

  if (list.error) return <ErrorState error={list.error} />;

  return (
    <Card>
      <CardHeader>
        <div className="flex items-center gap-2">
          <CardTitle>Interactions</CardTitle>
          <Badge variant="secondary">{list.rows.length}</Badge>
        </div>
        {canManage && !archived && (
          <CardAction>
            <LogInteractionButton
              organizationId={organizationId}
              customerId={customerId}
              timeZone={timeZone}
            />
          </CardAction>
        )}
      </CardHeader>
      <CardContent>
        {!list.isLoadingFirstPage && list.rows.length === 0 ? (
          <p className="text-sm text-muted-foreground">No interactions logged for this customer.</p>
        ) : (
          <ul className="divide-y text-sm">
            {list.rows.map((interaction) => (
              <li
                key={interaction.id}
                className="flex items-start justify-between gap-4 py-3 first:pt-0 last:pb-0"
              >
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge variant="outline">
                      {INTERACTION_TYPE_LABELS[interaction.interactionType] ?? interaction.interactionType}
                    </Badge>
                    <span className="text-xs text-muted-foreground">
                      <DateTimeText instant={interaction.occurredAt} timeZone={timeZone} />
                    </span>
                  </div>
                  {interaction.notes && (
                    <p className="text-sm whitespace-pre-line text-foreground/90">{interaction.notes}</p>
                  )}
                </div>
                {canManage && !archived && (
                  <InteractionActions
                    organizationId={organizationId}
                    customerId={customerId}
                    timeZone={timeZone}
                    interaction={interaction}
                  />
                )}
              </li>
            ))}
          </ul>
        )}
      </CardContent>
      <LoadMoreFooter
        noun="interactions"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </Card>
  );
}

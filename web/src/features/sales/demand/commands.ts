/** The backend prepares at most this many standing orders in one call (`PrepareDraftsRequest.templateIds`). */
export const PREPARE_BATCH_SIZE = 200;

/** Cuts a list into calls of at most `size` — the last one may be shorter; an empty list is no calls. */
export function inBatches<T>(items: readonly T[], size: number = PREPARE_BATCH_SIZE): T[][] {
  const batches: T[][] = [];
  for (let start = 0; start < items.length; start += size) batches.push(items.slice(start, start + size));
  return batches;
}

/** The standing orders due on the day that have no draft yet: what "Prepare" would create. */
export function pendingTemplateIds(
  deliveries: readonly { templateId: string; orderId?: string | null }[],
): string[] {
  return deliveries.filter((delivery) => !delivery.orderId).map((delivery) => delivery.templateId);
}

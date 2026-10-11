import type { components } from "@/generated/schema";

export type AuditEntryView = components["schemas"]["AuditEntryView"];

export type AuditRow = {
  id: string;
  occurredAt: string;
  actorId: string | null;
  action: string;
  entityType: string;
  entityId: string | null;
  correlationId: string | null;
  reason: string | null;
};

export function toAuditRow(view: AuditEntryView): AuditRow {
  return {
    id: view.id,
    occurredAt: view.occurredAt,
    actorId: view.actorId,
    action: view.action,
    entityType: view.entityType,
    entityId: view.entityId,
    correlationId: view.correlationId,
    reason: view.reason,
  };
}

/** `CATALOG.PRODUCT_CREATED` → `Product created`: the part after the module, words not constants. */
export function describeAction(action: string): string {
  const name = action.includes(".") ? action.slice(action.indexOf(".") + 1) : action;
  const words = name.toLowerCase().replace(/_/g, " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

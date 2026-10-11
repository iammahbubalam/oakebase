import * as z from "zod/mini";
import { idParam } from "@/lib/url/filter-fields";

/** The URL parameters of the audit log (rule D4): a malformed value reads as "not set". */
export const AUDIT_FILTERS = {
  actorId: idParam(),
  entityType: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64))),
  entityId: idParam(),
};

export type AuditFilters = { actorId?: string; entityType?: string; entityId?: string };

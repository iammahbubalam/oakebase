import { orgKey } from "@/data/query/keys";

/**
 * Cache keys for Zz probe. Every key starts with the organization (`orgKey`), so switching company
 * can never show another company's rows (rule D5).
 */
export const zzProbeKeys = {
  all: (organizationId: string) => orgKey(organizationId, "catalog", "zz-probe"),
  list: (organizationId: string, filters: Record<string, string> = {}) =>
    [...zzProbeKeys.all(organizationId), "list", filters] as const,
  detail: (organizationId: string, id: string) => [...zzProbeKeys.all(organizationId), "detail", id] as const,
};

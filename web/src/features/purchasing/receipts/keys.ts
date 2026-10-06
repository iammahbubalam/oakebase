import { orgKey } from "@/data/query/keys";

export const receiptsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "purchasing", "receipts"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...receiptsKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...receiptsKeys.all(organizationId), id] as const,
};

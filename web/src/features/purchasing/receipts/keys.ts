import { orgKey } from "@/data/query/keys";

export const receiptsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "purchasing", "receipts"),
  detail: (organizationId: string, id: string) => [...receiptsKeys.all(organizationId), id] as const,
};

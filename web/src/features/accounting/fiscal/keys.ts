import { orgKey } from "@/data/query/keys";

/** The fiscal calendar is a small server-rendered list; the key exists for invalidation (rule D5). */
export const fiscalKeys = {
  all: (organizationId: string) => orgKey(organizationId, "accounting", "fiscal"),
};

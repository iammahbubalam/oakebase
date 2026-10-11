import { orgKey } from "@/data/query/keys";

/** The chart of accounts is a small server-rendered list; the key exists for invalidation (rule D5). */
export const accountsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "accounting", "accounts"),
};

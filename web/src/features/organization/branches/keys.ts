import { orgKey } from "@/data/query/keys";

/** Branches are a small server-rendered list; the key exists for invalidation (rule D5). */
export const branchesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "organization", "branches"),
};

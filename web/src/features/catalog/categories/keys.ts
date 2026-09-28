import { orgKey } from "@/data/query/keys";

/** Cache keys for categories, organization first (rule D5). */
export const categoriesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "catalog", "categories"),
  list: (organizationId: string) => [...categoriesKeys.all(organizationId), "list"] as const,
};

import { orgKey } from "@/data/query/keys";

/** Cache keys for org units (rule D5); the screen is server-rendered, the key exists for invalidation. */
export const orgUnitsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "organization", "org-units"),
};

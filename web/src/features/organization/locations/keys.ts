import { orgKey } from "@/data/query/keys";

/** Cache keys for the structure (rule D5). The screens are server-rendered; the keys exist for invalidation after a write. */
export const locationsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "organization", "locations"),
};

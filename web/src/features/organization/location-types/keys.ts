import { orgKey } from "@/data/query/keys";

/** Cache keys for location types (rule D5); the screen is server-rendered, the key exists for invalidation. */
export const locationTypesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "organization", "location-types"),
};

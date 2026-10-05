import { orgKey } from "@/data/query/keys";

/**
 * Cache keys for Roles and Assignments.
 */
export const rolesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "identity", "roles"),
  list: (organizationId: string) => [...rolesKeys.all(organizationId), "list"] as const,
  detail: (organizationId: string, id: string) => [...rolesKeys.all(organizationId), "detail", id] as const,
  assignments: (organizationId: string, accountId: string) =>
    [...rolesKeys.all(organizationId), "assignments", accountId] as const,
};

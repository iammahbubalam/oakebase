import { orgKey } from "@/data/query/keys";
import type { UserFilters } from "./schemas";

export const usersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "identity", "users"),
  list: (organizationId: string, filters?: UserFilters) =>
    [...usersKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...usersKeys.all(organizationId), id] as const,
};

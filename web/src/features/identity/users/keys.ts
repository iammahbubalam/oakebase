import { orgKey } from "@/data/query/keys";

export const usersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "identity", "users"),
  list: (organizationId: string) => [...usersKeys.all(organizationId), "list"] as const,
  detail: (organizationId: string, id: string) => [...usersKeys.all(organizationId), id] as const,
};

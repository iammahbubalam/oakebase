import { orgKey } from "@/data/query/keys";

export const stockRulesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "stock-rules"),
  place: (organizationId: string, locationId: string) =>
    [...stockRulesKeys.all(organizationId), locationId] as const,
};

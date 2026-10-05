import { orgKey } from "@/data/query/keys";

export const adjustmentsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "adjustments"),
};

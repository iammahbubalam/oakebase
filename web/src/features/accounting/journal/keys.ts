import { orgKey } from "@/data/query/keys";

/** Cache keys for the journal (rule D5). */
export const journalKeys = {
  all: (organizationId: string) => orgKey(organizationId, "accounting", "journal"),
  list: (organizationId: string, filters: object) =>
    [...journalKeys.all(organizationId), "list", filters] as const,
};

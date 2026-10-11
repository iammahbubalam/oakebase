import { globalKey } from "@/data/query/keys";

/** The audit log spans organizations (super administrators only), so its key is global (rule D5). */
export const auditKeys = {
  all: () => globalKey("audit"),
  list: (filters: object) => [...auditKeys.all(), "list", filters] as const,
};

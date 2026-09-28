import { globalKey } from "@/data/query/keys";

/** Tax codes are deployment-wide: global keys (rule D5). */
export const taxCodesKeys = {
  all: () => globalKey("catalog", "tax-codes"),
  list: () => [...taxCodesKeys.all(), "list"] as const,
};

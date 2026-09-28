import { globalKey } from "@/data/query/keys";

/** Units are deployment-wide, so their keys are global, not per organization (rule D5). */
export const unitsKeys = {
  all: () => globalKey("catalog", "units"),
  list: () => [...unitsKeys.all(), "list"] as const,
};

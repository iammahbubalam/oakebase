import { globalKey } from "@/data/query/keys";

/** The list of all organizations is not inside any one of them: a global key (rule D5). */
export const organizationsKeys = {
  all: () => globalKey("organization", "organizations"),
};

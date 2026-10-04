import { orgKey } from "@/data/query/keys";

/** Cache keys for the company record (rule D5). The page is server-rendered; kept for invalidation. */
export const companyKeys = {
  all: (organizationId: string) => orgKey(organizationId, "organization", "company"),
};

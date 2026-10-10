import { orgKey } from "@/data/query/keys";

/** Cache keys for deliveries. Every key starts with the organization (`orgKey`), so switching company can never show another company's rows (rule D5). */
export const deliveriesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "sales", "deliveries"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...deliveriesKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) =>
    [...deliveriesKeys.all(organizationId), "detail", id] as const,
};

import { orgKey } from "@/data/query/keys";

/** Cache keys for standing orders (recurring order templates), rule D5. */
export const templatesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "sales", "templates"),
  forCustomer: (organizationId: string, customerId: string) =>
    [...templatesKeys.all(organizationId), "customer", customerId] as const,
  due: (organizationId: string, date: string) => [...templatesKeys.all(organizationId), "due", date] as const,
};

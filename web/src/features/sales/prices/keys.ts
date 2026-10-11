import { orgKey } from "@/data/query/keys";

/** Cache keys for customer prices (rule D5: organization first). */
export const customerPricesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "sales", "customer-prices"),
  forCustomer: (organizationId: string, customerId: string) =>
    [...customerPricesKeys.all(organizationId), customerId] as const,
};

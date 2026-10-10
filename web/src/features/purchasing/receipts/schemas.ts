import * as z from "zod/mini";

const filterText = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64)));

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const RECEIPT_FILTERS = {
  branchId: filterText(),
  warehouseId: filterText(),
  supplierId: filterText(),
  purchaseOrderId: filterText(),
  from: filterText(),
  to: filterText(),
};

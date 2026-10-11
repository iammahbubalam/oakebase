import "server-only";

// Public, server-only surface of the customer area (folder-structure.md).
export {
  loadCustomer,
  loadCustomerAddresses,
  loadCustomerContacts,
  loadCustomerInteractions,
  loadCustomerOptions,
  loadCustomerFilterOptions,
  type CustomerOption,
  loadCustomersScreen,
} from "./customers/loaders";
export { canManageCustomers } from "./customers/policies";
export { CUSTOMER_FILTERS } from "./customers/schemas";

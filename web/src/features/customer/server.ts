import "server-only";

// Public, server-only surface of the customer area (folder-structure.md).
export {
  loadCustomer,
  loadCustomerAddresses,
  loadCustomerContacts,
  loadCustomerInteractions,
  loadCustomerOption,
  loadCustomerOptions,
  loadCustomerFilterOptions,
  type CustomerOption,
  loadCustomersScreen,
} from "./customers/loaders";
export { CustomerFilter } from "./customers/components/customer-filter";
export { canManageCustomers, canReadCustomers } from "./customers/policies";
export { CUSTOMER_FILTERS } from "./customers/schemas";

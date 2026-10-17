// Public, browser-safe surface of the customer area (folder-structure.md).
export { CustomersPage } from "./customers/components/customers-page";
export { CustomerDetail } from "./customers/components/customer-detail";
export { CustomerForm } from "./customers/components/customer-form.client";
export { AddressForm } from "./customers/components/address-form.client";
export { CustomerAddresses } from "./customers/components/customer-addresses";
export { ContactForm } from "./customers/components/contact-form.client";
export { CustomerContacts } from "./customers/components/customer-contacts";
export { InteractionForm } from "./customers/components/interaction-form.client";
export { CustomerInteractions } from "./customers/components/customer-interactions";
export {
  customerAddressFormDefaults,
  customerContactFormDefaults,
  customerInteractionFormDefaults,
  customerFormDefaults,
} from "./customers/schemas";
export { searchCustomers, customerSearchKey } from "./customers/search";

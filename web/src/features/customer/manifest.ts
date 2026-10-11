import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the customer area. */
export const manifest: AreaManifest = {
  area: "customer",
  menu: [
    menuEntry({
      href: "/customers",
      label: "Customers",
      icon: "customers",
      permission: "CUSTOMER.READ",
      description: "Customers, prices and delivery schedules",
    }),
  ],
};

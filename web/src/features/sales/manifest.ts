import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the sales area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "sales",
  menu: [
    menuEntry({
      href: "/sales/orders",
      label: "Sales",
      icon: "sales",
      permission: "SALES.READ",
      description: "Sales orders, deliveries, invoices, customer receipts and quick sales",
      ready: true,
    }),
  ],
};

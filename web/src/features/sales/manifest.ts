import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the sales area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "sales",
  menu: [
    menuEntry({
      href: "/sales",
      label: "Sales",
      icon: "sales",
      permission: "SALES.READ",
      description: "Orders, quick sale, deliveries, invoices and receipts",
    }),
  ],
};

import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the purchasing area. */
export const manifest: AreaManifest = {
  area: "purchasing",
  menu: [
    menuEntry({
      href: "/purchasing",
      label: "Purchasing",
      icon: "purchasing",
      permission: "PURCHASING.READ",
      description: "Purchase orders, goods receipts, supplier invoices and payments",
    }),
  ],
};

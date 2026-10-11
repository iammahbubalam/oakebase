import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the inventory area. */
export const manifest: AreaManifest = {
  area: "inventory",
  menu: [
    menuEntry({
      href: "/inventory",
      label: "Inventory",
      icon: "inventory",
      permission: "INVENTORY.READ",
      description: "Stock on hand, batches, adjustments and transfers",
    }),
  ],
};

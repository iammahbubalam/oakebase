import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the inventory area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "inventory",
  menu: [
    menuEntry({
      href: "/inventory",
      label: "Inventory",
      icon: "inventory",
      permission: "INVENTORY.READ",
      ready: true,
      description: "Stock on hand, batches, adjustments and transfers",
    }),
  ],
};

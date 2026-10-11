import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the supplier area. */
export const manifest: AreaManifest = {
  area: "supplier",
  menu: [
    menuEntry({
      href: "/suppliers",
      label: "Suppliers",
      icon: "suppliers",
      permission: "SUPPLIER.READ",
      description: "Suppliers and their statements",
    }),
  ],
};

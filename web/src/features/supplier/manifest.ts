import type { AreaManifest } from "@/components/shell/menu";

/** Menu entries of the supplier area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "supplier",
  menu: [
    {
      href: "/suppliers",
      label: "Suppliers",
      icon: "suppliers",
      permission: "SUPPLIER.READ",
      description: "Suppliers and their statements",
    },
  ],
};

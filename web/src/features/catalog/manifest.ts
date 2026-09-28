import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the catalog area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "catalog",
  menu: [
    menuEntry({
      href: "/catalog/products",
      label: "Products",
      icon: "products",
      permission: "CATALOG.PRODUCT_READ",
      description: "Products, units and conversions",
      ready: true,
    }),
    menuEntry({
      href: "/catalog",
      label: "Catalog setup",
      icon: "catalog",
      permission: "CATALOG.CATEGORY_READ",
      description: "Categories, units of measure and tax codes",
      ready: true,
    }),
  ],
};

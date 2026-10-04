import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the organization area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "organization",
  menu: [
    menuEntry({
      href: "/organization",
      label: "Organization",
      icon: "organization",
      permission: "ORGANIZATION.READ",
      description: "Company, branches and warehouses",
      ready: true,
    }),
  ],
};

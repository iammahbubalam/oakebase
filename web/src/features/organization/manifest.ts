import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the organization area. */
export const manifest: AreaManifest = {
  area: "organization",
  menu: [
    menuEntry({
      href: "/organization",
      label: "Organization",
      icon: "organization",
      permission: "ORGANIZATION.READ",
      description: "Company, locations and org units",
    }),
    menuEntry({
      href: "/organizations",
      label: "Companies",
      icon: "organization",
      superAdminOnly: true,
      description: "Create and manage every company",
    }),
  ],
};

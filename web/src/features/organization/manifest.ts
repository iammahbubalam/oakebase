import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the organization area. */
export const manifest: AreaManifest = {
  area: "organization",
  menu: [
    menuEntry({
      href: "/organization",
      label: "Organization",
      icon: "organization",
      // The company details, or any of the structure screens (a place manager holds no company-level permission).
      permission: ["ORGANIZATION.READ", "ORGANIZATION.LOCATION_READ", "ORGANIZATION.ORG_UNIT_READ"],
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

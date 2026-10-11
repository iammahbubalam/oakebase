import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the audit area: the audit log, for super administrators only. */
export const manifest: AreaManifest = {
  area: "audit",
  menu: [
    menuEntry({
      href: "/audit",
      label: "Audit log",
      icon: "audit",
      superAdminOnly: true,
      ready: true,
      description: "Who did what, when — for super administrators",
    }),
  ],
};

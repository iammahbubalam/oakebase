import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the accounting area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "accounting",
  menu: [
    menuEntry({
      href: "/accounting",
      label: "Accounting",
      icon: "accounting",
      permission: "ACCOUNTING.READ",
      description: "Chart of accounts, journal, trial balance and fiscal periods",
      ready: true,
    }),
  ],
};

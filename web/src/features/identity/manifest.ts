import { menuEntry, type AreaManifest } from "@/components/shell/menu";

/** Menu entries of the identity area. Flip `ready: true` when a screen replaces the placeholder. */
export const manifest: AreaManifest = {
  area: "identity",
  menu: [
    menuEntry({
      href: "/users",
      label: "Users & roles",
      icon: "users",
      permission: "IDENTITY.USER_READ",
      description: "Users, roles and sign-in sessions",
      ready: true,
    }),
  ],
};

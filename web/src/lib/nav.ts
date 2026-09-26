import {
  BookOpenIcon,
  Building2Icon,
  HandCoinsIcon,
  HomeIcon,
  PackageIcon,
  ShoppingCartIcon,
  TagsIcon,
  TruckIcon,
  UsersIcon,
  WarehouseIcon,
  type LucideIcon,
} from "lucide-react";

export type NavItem = {
  /** URL segment — `/sales`, `/catalog/products`. */
  href: string;
  label: string;
  icon: LucideIcon;
  /** Shown only to users holding this permission somewhere (docs/core/api/permission-catalog.md). */
  permission?: string;
  /** `true` once the screen exists; otherwise the route shows a "coming soon" placeholder. */
  ready?: boolean;
  description: string;
};

/** The sidebar, in the order the business uses the system. One place to add a module screen. */
export const NAV: NavItem[] = [
  { href: "/", label: "Home", icon: HomeIcon, ready: true, description: "Overview" },
  {
    href: "/sales",
    label: "Sales",
    icon: ShoppingCartIcon,
    permission: "SALES.READ",
    description: "Orders, quick sale, deliveries, invoices and receipts",
  },
  {
    href: "/inventory",
    label: "Inventory",
    icon: WarehouseIcon,
    permission: "INVENTORY.READ",
    description: "Stock on hand, batches, adjustments and transfers",
  },
  {
    href: "/purchasing",
    label: "Purchasing",
    icon: TruckIcon,
    permission: "PURCHASING.READ",
    description: "Purchase orders, goods receipts, supplier invoices and payments",
  },
  {
    href: "/customers",
    label: "Customers",
    icon: UsersIcon,
    permission: "CUSTOMER.READ",
    description: "Customers, prices and delivery schedules",
  },
  {
    href: "/suppliers",
    label: "Suppliers",
    icon: HandCoinsIcon,
    permission: "SUPPLIER.READ",
    description: "Suppliers and their statements",
  },
  {
    href: "/catalog/products",
    label: "Products",
    icon: PackageIcon,
    permission: "CATALOG.PRODUCT_READ",
    ready: true,
    description: "Products, units and conversions",
  },
  {
    href: "/catalog",
    label: "Catalog setup",
    icon: TagsIcon,
    permission: "CATALOG.CATEGORY_READ",
    description: "Categories, units of measure and tax codes",
  },
  {
    href: "/accounting",
    label: "Accounting",
    icon: BookOpenIcon,
    permission: "ACCOUNTING.READ",
    description: "Chart of accounts, journal, trial balance and fiscal periods",
  },
  {
    href: "/organization",
    label: "Organization",
    icon: Building2Icon,
    permission: "ORGANIZATION.READ",
    description: "Company, branches and warehouses",
  },
  {
    href: "/users",
    label: "Users & roles",
    icon: UsersIcon,
    permission: "IDENTITY.USER_READ",
    description: "Users, roles and sign-in sessions",
  },
];

export function findNav(href: string): NavItem | undefined {
  return NAV.find((item) => item.href === href);
}

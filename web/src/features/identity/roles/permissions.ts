import { Permission, type PermissionCode } from "@/generated/permissions";

export type PermissionDefinition = {
  code: PermissionCode;
  action: string;
  description: string;
};

export type ModulePermissionGroup = {
  module: string;
  label: string;
  permissions: PermissionDefinition[];
};

export const PERMISSION_MODULE_LABELS: Record<string, string> = {
  ACCOUNTING: "Accounting",
  CATALOG: "Catalog",
  CUSTOMER: "Customer",
  IDENTITY: "Identity & Access",
  INVENTORY: "Inventory",
  ORGANIZATION: "Organization",
  PURCHASING: "Purchasing",
  SALES: "Sales",
  SUPPLIER: "Supplier",
};

/**
 * All permissions grouped by their module prefix, with human-readable action names
 * and catalog descriptions.
 */
export const MODULE_PERMISSIONS: ModulePermissionGroup[] = [
  {
    module: "ACCOUNTING",
    label: "Accounting",
    permissions: [
      {
        code: Permission.ACCOUNTING_READ,
        action: "View accounting",
        description: "View chart of accounts, fiscal calendar, journal entries and trial balance.",
      },
      {
        code: Permission.ACCOUNTING_POST,
        action: "Post journal entries",
        description: "Post manual journal entries and reverse existing ones.",
      },
      {
        code: Permission.ACCOUNTING_MANAGE_ACCOUNTS,
        action: "Manage accounts",
        description: "Create, rename and archive accounts, assign roles, and create fiscal years.",
      },
      {
        code: Permission.ACCOUNTING_CLOSE_PERIOD,
        action: "Close fiscal periods",
        description: "Close and reopen fiscal periods.",
      },
    ],
  },
  {
    module: "CATALOG",
    label: "Catalog",
    permissions: [
      {
        code: Permission.CATALOG_PRODUCT_READ,
        action: "View products",
        description: "View products within an organization.",
      },
      {
        code: Permission.CATALOG_PRODUCT_MANAGE,
        action: "Manage products",
        description: "Create, edit and archive products, and manage UoM conversions.",
      },
      {
        code: Permission.CATALOG_PRICE_READ,
        action: "View prices",
        description: "View product current selling prices.",
      },
      {
        code: Permission.CATALOG_PRICE_MANAGE,
        action: "Manage prices",
        description: "Set and update product selling prices.",
      },
      {
        code: Permission.CATALOG_CATEGORY_READ,
        action: "View categories",
        description: "View product categories.",
      },
      {
        code: Permission.CATALOG_CATEGORY_MANAGE,
        action: "Manage categories",
        description: "Create, rename and archive categories.",
      },
      {
        code: Permission.CATALOG_UOM_READ,
        action: "View units of measure",
        description: "View global units of measure.",
      },
      {
        code: Permission.CATALOG_UOM_MANAGE,
        action: "Manage units of measure",
        description: "Create and rename global units of measure.",
      },
      {
        code: Permission.CATALOG_TAX_CODE_READ,
        action: "View tax codes",
        description: "View global tax codes and rates.",
      },
      {
        code: Permission.CATALOG_TAX_CODE_MANAGE,
        action: "Manage tax codes",
        description: "Create and rename global tax codes.",
      },
    ],
  },
  {
    module: "CUSTOMER",
    label: "Customer",
    permissions: [
      {
        code: Permission.CUSTOMER_READ,
        action: "View customers",
        description: "View customers, addresses, contacts, and interaction timeline.",
      },
      {
        code: Permission.CUSTOMER_MANAGE,
        action: "Manage customers",
        description:
          "Create, edit and archive customers, advance pipeline stage, manage addresses, contacts, and log interactions.",
      },
      {
        code: Permission.CUSTOMER_LOCATE,
        action: "Set customer map locations",
        description:
          "Set or clear the map location of an existing customer address, for a delivery man or field rep who may not edit customers. Used together with View customers.",
      },
    ],
  },
  {
    module: "IDENTITY",
    label: "Identity & Access",
    permissions: [
      {
        code: Permission.IDENTITY_USER_READ,
        action: "View users",
        description: "View staff accounts and their role assignments.",
      },
      {
        code: Permission.IDENTITY_USER_MANAGE,
        action: "Manage users",
        description: "Create staff accounts, reset passwords, disable and re-enable them.",
      },
      {
        code: Permission.IDENTITY_ROLE_READ,
        action: "View roles",
        description: "View roles and their permission sets.",
      },
      {
        code: Permission.IDENTITY_ROLE_MANAGE,
        action: "Manage roles",
        description: "Create and edit custom roles and their permissions.",
      },
      {
        code: Permission.IDENTITY_ROLE_ASSIGN,
        action: "Assign roles",
        description:
          "Grant or revoke role assignments for users over the organization, an org unit or a location.",
      },
      {
        code: Permission.IDENTITY_SESSION_REVOKE,
        action: "Revoke sessions",
        description: "End another user's active sign-in sessions.",
      },
    ],
  },
  {
    module: "INVENTORY",
    label: "Inventory",
    permissions: [
      {
        code: Permission.INVENTORY_READ,
        action: "View inventory",
        description: "View stock balances, reservations, and movement ledger.",
      },
      {
        code: Permission.INVENTORY_ADJUST,
        action: "Stock adjustments & batches",
        description:
          "Post stock adjustments (wastage, recount, opening balance), see and post stock counts, and manage batch status.",
      },
      {
        code: Permission.INVENTORY_TRANSFER_REQUEST,
        action: "Request stock",
        description:
          "Ask for stock to be sent to a place, or cancel your own request (held at the place that receives).",
      },
      {
        code: Permission.INVENTORY_TRANSFER_DISPATCH,
        action: "Send stock",
        description: "Send stock out of a place, or refuse a request (held at the place that sends).",
      },
      {
        code: Permission.INVENTORY_TRANSFER_RECEIVE,
        action: "Receive stock",
        description:
          "Confirm stock that arrived at a place; a shortage becomes a transit loss (held at the place that receives).",
      },
      {
        code: Permission.INVENTORY_COUNT,
        action: "Count stock",
        description:
          "Open, fill in and cancel a stock count. Without the adjustment permission the sheet is blind: it does not show what the books expect.",
      },
      {
        code: Permission.INVENTORY_SETTINGS_MANAGE,
        action: "Inventory settings",
        description: "Change a place's stock rules, such as whether it may go below zero.",
      },
    ],
  },
  {
    module: "ORGANIZATION",
    label: "Organization",
    permissions: [
      {
        code: Permission.ORGANIZATION_READ,
        action: "View organization",
        description: "View company profile, currency, timezone, and status.",
      },
      {
        code: Permission.ORGANIZATION_MANAGE,
        action: "Manage organization",
        description: "Update company profile and core settings.",
      },
      {
        code: Permission.ORGANIZATION_LOCATION_READ,
        action: "View locations",
        description: "View the places stock is held and sold (the list shows only what the person reaches).",
      },
      {
        code: Permission.ORGANIZATION_LOCATION_MANAGE,
        action: "Manage locations",
        description:
          "Edit a location's name and contact; create, move, retype, switch abilities on or off, and archive locations inside the part of the structure it is held over.",
      },
      {
        code: Permission.ORGANIZATION_LOCATION_TYPE_MANAGE,
        action: "Manage location types",
        description: "Define this company's own location types and the abilities each one starts with.",
      },
      {
        code: Permission.ORGANIZATION_ORG_UNIT_READ,
        action: "View org units",
        description: "View the org units (who is responsible for which places).",
      },
      {
        code: Permission.ORGANIZATION_ORG_UNIT_MANAGE,
        action: "Manage org units",
        description: "Create, rename, move and archive org units.",
      },
    ],
  },
  {
    module: "PURCHASING",
    label: "Purchasing",
    permissions: [
      {
        code: Permission.PURCHASING_READ,
        action: "View purchasing",
        description:
          "View purchase orders, goods receipts, supplier invoices, payments, and direct purchases.",
      },
      {
        code: Permission.PURCHASING_MANAGE,
        action: "Manage purchase orders",
        description: "Create, edit, cancel, or close purchase orders.",
      },
      {
        code: Permission.PURCHASING_APPROVE,
        action: "Approve purchase orders",
        description: "Approve draft purchase orders.",
      },
      {
        code: Permission.PURCHASING_RECEIVE,
        action: "Receive goods",
        description: "Record goods receipts against purchase orders, and post reversals.",
      },
      {
        code: Permission.PURCHASING_INVOICE,
        action: "Record supplier invoices",
        description: "Record and match supplier invoices against receipts.",
      },
      {
        code: Permission.PURCHASING_PAY,
        action: "Record supplier payments",
        description: "Record payments against supplier invoices and running balances.",
      },
      {
        code: Permission.PURCHASING_DIRECT_PURCHASE,
        action: "Direct purchases",
        description: "Record cash and informal purchases without a purchase order.",
      },
    ],
  },
  {
    module: "SALES",
    label: "Sales",
    permissions: [
      {
        code: Permission.SALES_READ,
        action: "View sales",
        description: "View sales orders, deliveries, invoices, receipts, and templates.",
      },
      {
        code: Permission.SALES_SELL,
        action: "Create sales & deliver",
        description:
          "Create sales orders, confirm orders, issue deliveries, create invoices, or run quick sales.",
      },
      {
        code: Permission.SALES_MANAGE,
        action: "Manage sales orders",
        description: "Cancel or close sales orders.",
      },
      {
        code: Permission.SALES_RECEIVE,
        action: "Record customer receipts",
        description: "Record payments received from customers.",
      },
      {
        code: Permission.SALES_MANAGE_PRICES,
        action: "Manage customer prices",
        description: "Set customer-specific contract selling prices.",
      },
      {
        code: Permission.SALES_MANAGE_TEMPLATES,
        action: "Manage recurring templates",
        description: "Create, edit, pause, and archive recurring delivery templates.",
      },
    ],
  },
  {
    module: "SUPPLIER",
    label: "Supplier",
    permissions: [
      {
        code: Permission.SUPPLIER_READ,
        action: "View suppliers",
        description: "View suppliers, addresses, and contacts.",
      },
      {
        code: Permission.SUPPLIER_MANAGE,
        action: "Manage suppliers",
        description: "Create, edit and archive suppliers, and manage addresses and contacts.",
      },
    ],
  },
];

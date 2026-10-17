import { expect, type Page } from "@playwright/test";
import { Backend, uniqueCode } from "./backend";

/**
 * The demo company's shape and people (guide §5), built in each spec's own fresh organization so a run owns its data (Q3):
 *
 *   Region Dhaka ▸ Area Gulshan ▸ Gulshan Branch ─ operates Gulshan Shop (GUL, with a back room)
 *   Region Dhaka ─ operates Dhaka Wholesale (WHS), Central Warehouse (CENTRAL), Central DC (DC, sells)
 *   Region Chattogram ─ operates Chattogram Shop (CTG)
 *
 * so Gulshan Shop is reached through two levels of org unit — the case `can()` has to get right — and nothing in Chattogram is
 * reached from Dhaka. The roles are the demo's (`scripts/demo/load_demo.py`).
 */
export type PersonaKey = "manager" | "shop" | "counter" | "store" | "region" | "dc" | "accounts";
export type PlaceKey = "whs" | "gul" | "gulRoom" | "ctg" | "central" | "dc";
export type Persona = { key: PersonaKey; username: string; password: string; userId: string };

export type Company = {
  organizationId: string;
  slug: string;
  places: Record<PlaceKey, { id: string; code: string; name: string }>;
  units: Record<"dhaka" | "gulshan" | "gulshanBranch" | "ctg", { id: string; name: string }>;
  personas: Record<PersonaKey, Persona>;
  /** A draft sales order at each place that can sell, and the product/customer behind them. */
  orders: Partial<Record<PlaceKey, string>>;
  product: { id: string; uomId: string };
  customer: { id: string };
};

const ROLES: Record<string, string[]> = {
  LOOKUPS: [
    "ORGANIZATION.READ",
    "ORGANIZATION.LOCATION_READ",
    "ORGANIZATION.ORG_UNIT_READ",
    "CATALOG.PRODUCT_READ",
    "CATALOG.CATEGORY_READ",
    "CATALOG.PRICE_READ",
    "CATALOG.UOM_READ",
    "CUSTOMER.READ",
    "SUPPLIER.READ",
  ],
  /**
   * The lookups a person acting at one place still needs (the catalog and the parties are the organization's), **without** any
   * right to read the structure: B-008 says a person sees the places they act in whatever they hold there, so this persona
   * must still find, pick and be checked against their own place.
   */
  LOOKUPS_NO_STRUCTURE: [
    "ORGANIZATION.READ",
    "CATALOG.PRODUCT_READ",
    "CATALOG.CATEGORY_READ",
    "CATALOG.PRICE_READ",
    "CATALOG.UOM_READ",
    "CUSTOMER.READ",
    "SUPPLIER.READ",
  ],
  STORE_MANAGER: [
    "SALES.READ",
    "SALES.SELL",
    "SALES.RECEIVE",
    "SALES.MANAGE",
    "SALES.MANAGE_TEMPLATES",
    "INVENTORY.READ",
    "INVENTORY.ADJUST",
    "INVENTORY.TRANSFER_REQUEST",
    "INVENTORY.TRANSFER_RECEIVE",
    "INVENTORY.TRANSFER_DISPATCH",
    "PURCHASING.READ",
    "PURCHASING.RECEIVE",
    "PURCHASING.DIRECT_PURCHASE",
  ],
  REGIONAL_MANAGER: [
    "SALES.READ",
    "INVENTORY.READ",
    "INVENTORY.TRANSFER_REQUEST",
    "INVENTORY.TRANSFER_RECEIVE",
    "INVENTORY.TRANSFER_DISPATCH",
    "PURCHASING.READ",
    "ORGANIZATION.LOCATION_READ",
    "ORGANIZATION.ORG_UNIT_READ",
  ],
  COUNTER: ["SALES.READ", "SALES.SELL", "SALES.RECEIVE", "INVENTORY.READ", "INVENTORY.TRANSFER_REQUEST"],
  STOREKEEPER: [
    "INVENTORY.READ",
    "INVENTORY.ADJUST",
    "INVENTORY.TRANSFER_REQUEST",
    "INVENTORY.TRANSFER_DISPATCH",
    "INVENTORY.TRANSFER_RECEIVE",
    "PURCHASING.READ",
    "PURCHASING.RECEIVE",
    "PURCHASING.DIRECT_PURCHASE",
  ],
  ACCOUNTANT: [
    "ACCOUNTING.READ",
    "ACCOUNTING.POST",
    "ACCOUNTING.CLOSE_PERIOD",
    "SALES.READ",
    "SALES.RECEIVE",
    "PURCHASING.READ",
    "PURCHASING.INVOICE",
    "PURCHASING.PAY",
    "PURCHASING.MANAGE",
    "PURCHASING.APPROVE",
    "CUSTOMER.READ",
    "SUPPLIER.READ",
    "ORGANIZATION.READ",
  ],
};

/** Builds the company and its people through the administrator's client. */
export async function buildCompany(admin: Backend): Promise<Company> {
  const code = uniqueCode("E2E");
  const organization = await admin.createOrganization(code, `E2E Org ${code}`);
  const org = organization.id;

  const dhaka = await admin.createOrgUnit(org, "DHAKA", "REGION", "Region Dhaka");
  const gulshan = await admin.createOrgUnit(org, "GULSHAN", "AREA", "Area Gulshan", dhaka.id);
  const gulshanBranch = await admin.createOrgUnit(org, "GULB", "BRANCH", "Gulshan Branch", gulshan.id);
  const ctgUnit = await admin.createOrgUnit(org, "CTGR", "REGION", "Region Chattogram");

  const whs = await admin.createLocation(org, "WHS", "Dhaka Wholesale", "STORE", undefined, dhaka.id);
  const central = await admin.createLocation(
    org,
    "CENTRAL",
    "Central Warehouse",
    "WAREHOUSE",
    undefined,
    dhaka.id,
  );
  const dc = await admin.createLocation(org, "DC", "Central DC", "WAREHOUSE", undefined, dhaka.id, [
    "HOLD_STOCK",
    "RECEIVE",
    "SELL",
  ]);
  const gul = await admin.createLocation(org, "GUL", "Gulshan Shop", "STORE", undefined, gulshanBranch.id);
  const gulRoom = await admin.createLocation(org, "GULROOM", "Gulshan back room", "STOCK_ROOM", gul.id);
  const ctg = await admin.createLocation(org, "CTG", "Chattogram Shop", "STORE", undefined, ctgUnit.id);

  const uom = await admin.createUom(org, uniqueCode("U"), "Litre");
  const product = await admin.createProduct(org, {
    code: uniqueCode("OIL"),
    name: "Mustard oil",
    baseUomId: uom.id,
  });
  await admin.setProductPrice(org, product.id, "150");
  const customer = await admin.createCustomer(org, uniqueCode("C"), "Banani Mini Mart");

  const roleIds: Record<string, string> = {};
  for (const [name, permissions] of Object.entries(ROLES)) {
    roleIds[name] = (
      await admin.createRole(org, `${name}_${uniqueCode("R").slice(-6)}`.slice(0, 20), name, permissions)
    ).id;
  }

  const spec: [PersonaKey, string, [string, "ORGANIZATION" | "ORG_UNIT" | "LOCATION", string][]][] = [
    [
      "manager",
      "Rahim",
      [
        ["LOOKUPS", "ORGANIZATION", org],
        ["STORE_MANAGER", "LOCATION", whs.id],
      ],
    ],
    [
      "shop",
      "Salma",
      [
        ["LOOKUPS", "ORGANIZATION", org],
        ["STORE_MANAGER", "LOCATION", gul.id],
      ],
    ],
    [
      "counter",
      "Jamal",
      [
        ["LOOKUPS_NO_STRUCTURE", "ORGANIZATION", org],
        ["COUNTER", "LOCATION", ctg.id],
      ],
    ],
    [
      "store",
      "Karim",
      [
        ["LOOKUPS", "ORGANIZATION", org],
        ["STOREKEEPER", "LOCATION", central.id],
      ],
    ],
    [
      "region",
      "Farhana",
      [
        ["LOOKUPS", "ORGANIZATION", org],
        ["REGIONAL_MANAGER", "ORG_UNIT", dhaka.id],
      ],
    ],
    [
      "dc",
      "Tahmina",
      [
        ["LOOKUPS", "ORGANIZATION", org],
        ["STORE_MANAGER", "LOCATION", dc.id],
      ],
    ],
    ["accounts", "Nasrin", [["ACCOUNTANT", "ORGANIZATION", org]]],
  ];
  const personas = {} as Record<PersonaKey, Persona>;
  for (const [key, display, assignments] of spec) {
    const password = `Pw-${uniqueCode("x")}-9z!`;
    const username = `${key}${uniqueCode("u").slice(-6)}`.toLowerCase();
    const user = await admin.createUser(org, username, display, password);
    for (const [role, scopeType, scopeId] of assignments)
      await admin.assignRole(user.id, roleIds[role]!, scopeType, scopeId);
    personas[key] = { key, username, password, userId: user.id };
  }

  // Stock where the shops sell from, and a draft sales order at each place that can sell.
  const orders: Partial<Record<PlaceKey, string>> = {};
  for (const [key, place] of [
    ["whs", whs],
    ["gul", gul],
    ["ctg", ctg],
    ["dc", dc],
  ] as const) {
    await admin.addStock(place.id, product.id, "100", "40");
    const order = await admin.createSalesOrder({
      organizationId: org,
      locationId: place.id,
      customerId: customer.id,
      productId: product.id,
      uomId: uom.id,
      quantity: "2",
      unitPrice: "150",
    });
    orders[key] = order.id;
  }

  const ref = (p: { id: string; code: string; name: string }) => ({ id: p.id, code: p.code, name: p.name });
  return {
    organizationId: org,
    slug: organization.code.toLowerCase(),
    places: {
      whs: ref(whs),
      gul: ref(gul),
      gulRoom: ref(gulRoom),
      ctg: ref(ctg),
      central: ref(central),
      dc: ref(dc),
    },
    units: {
      dhaka: { id: dhaka.id, name: dhaka.name },
      gulshan: { id: gulshan.id, name: gulshan.name },
      gulshanBranch: { id: gulshanBranch.id, name: gulshanBranch.name },
      ctg: { id: ctgUnit.id, name: ctgUnit.name },
    },
    personas,
    orders,
    product: { id: product.id, uomId: uom.id },
    customer: { id: customer.id },
  };
}

/** Signs a persona in through the real login page. */
export async function loginAs(page: Page, persona: Persona): Promise<void> {
  await page.goto("/login");
  await page.getByLabel("Username").fill(persona.username);
  await page.getByLabel("Password").fill(persona.password);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
}

/** A permission code (`SALES.SELL`) is the system's word, never the person's: no page may show one. */
const PERMISSION_WORD =
  /\b(?:ACCOUNTING|CATALOG|CUSTOMER|IDENTITY|INVENTORY|ORGANIZATION|PURCHASING|SALES|SUPPLIER)\.[A-Z_]{3,}\b/;

export async function expectNoPermissionCodes(page: Page): Promise<void> {
  const text = await page.locator("body").innerText();
  expect(text.match(PERMISSION_WORD)?.[0] ?? null).toBeNull();
}

/** The message a person sees for something that is missing or outside their reach — one wording for both (backend rule 16). */
export const NOT_FOUND_TEXT = "Not found, or not available to you.";

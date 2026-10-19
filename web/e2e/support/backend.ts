import { request, type APIRequestContext } from "@playwright/test";
import type { components } from "../../src/generated/schema";
import { AUTH_STATE, e2eEnv } from "./env";

type OrganizationView = components["schemas"]["OrganizationView"];
type UomView = components["schemas"]["UomView"];
type CategoryView = components["schemas"]["CategoryView"];
type ProductView = components["schemas"]["ProductView"];
type LocationView = components["schemas"]["LocationView"];
type LocationTypeView = components["schemas"]["LocationTypeView"];
type OrgUnitView = components["schemas"]["OrgUnitView"];
type CustomerView = components["schemas"]["CustomerView"];
type SalesOrderResponse = components["schemas"]["SalesOrderResponse"];
type SupplierView = components["schemas"]["SupplierView"];

/**
 * Creates the data a test owns, through the same door the browser uses (our `/api/backend` proxy,
 * with the signed-in cookies) — so the proxy, cookies and backend are exercised too. Every code is
 * unique per run: tests never depend on seed data and never collide with an earlier run (W-026).
 */
export class Backend {
  private constructor(private readonly http: APIRequestContext) {}

  /** A client signed in as a given user — the persona suites call the API exactly as that person's browser would. */
  static async asUser(username: string, password: string): Promise<Backend> {
    const http = await request.newContext({
      baseURL: e2eEnv.baseURL,
      extraHTTPHeaders: { Origin: e2eEnv.baseURL },
    });
    // The server limits sign-in attempts per address (COMMON.RATE_LIMITED, with Retry-After): a whole suite signs in often
    // enough to meet it. Wait as long as the server says — bounded — rather than failing a test that did nothing wrong.
    let login = await http.post("/api/auth/login", { data: { username, password } });
    for (let waited = 0; login.status() === 429 && waited < 2; waited++) {
      const seconds = Number(login.headers()["retry-after"]);
      await new Promise((done) =>
        setTimeout(done, Math.min(Number.isFinite(seconds) && seconds > 0 ? seconds : 20, 60) * 1000),
      );
      login = await http.post("/api/auth/login", { data: { username, password } });
    }
    if (!login.ok()) throw new Error(`login as ${username} → ${login.status()} ${await login.text()}`);
    return new Backend(http);
  }

  static async signedIn(): Promise<Backend> {
    const http = await request.newContext({
      baseURL: e2eEnv.baseURL,
      storageState: AUTH_STATE,
      // Our proxy refuses cross-origin writes; a real browser sends Origin on every POST.
      extraHTTPHeaders: { Origin: e2eEnv.baseURL },
    });
    return new Backend(http);
  }

  async dispose() {
    await this.http.dispose();
  }

  /** A new organization for this test, with the country's usual settings. */
  async createOrganization(code: string, name: string): Promise<OrganizationView> {
    return this.post("/api/v1/organizations", { code, name, baseCurrency: "BDT", timezone: "Asia/Dhaka" });
  }

  async createUom(organizationId: string, code: string, name: string): Promise<UomView> {
    return this.post("/api/v1/uoms", { organizationId, code, name });
  }

  async createCategory(organizationId: string, code: string, name: string): Promise<CategoryView> {
    return this.post("/api/v1/categories", { organizationId, code, name });
  }

  async createProduct(organizationId: string, fields: { code: string; name: string; baseUomId: string }) {
    return this.post<ProductView>("/api/v1/products", { organizationId, ...fields });
  }

  /**
   * A place. `STORE` sells, receives and holds stock; `WAREHOUSE` receives and holds (it cannot sell), `OFFICE` does nothing with stock — the system types'
   * own defaults, so a test says what the place is for and gets exactly that.
   */
  async createLocation(
    organizationId: string,
    code: string,
    name: string,
    type: "STORE" | "WAREHOUSE" | "STOCK_ROOM" | "OFFICE" = "STORE",
    parentLocationId?: string,
    operatedByOrgUnitId?: string,
    /** Override the type's starting abilities (e.g. a warehouse that also sells). */
    capabilities?: string[],
  ): Promise<LocationView> {
    const types = await this.get<LocationTypeView[]>(
      `/api/v1/organizations/${organizationId}/location-types`,
    );
    const locationTypeId = types.find((t) => t.code === type)?.id;
    if (!locationTypeId) throw new Error(`No location type ${type} for ${organizationId}`);
    return this.post("/api/v1/locations", {
      organizationId,
      code,
      name,
      locationTypeId,
      parentLocationId,
      operatedByOrgUnitId,
      capabilities,
    });
  }

  /** Change what a place can do (a whole-record `PUT`, as the screen does): switching selling off, say. */
  async setCapabilities(locationId: string, capabilities: string[]): Promise<LocationView> {
    const current = await this.get<LocationView>(`/api/v1/locations/${locationId}`);
    const response = await this.http.put(`/api/backend/api/v1/locations/${locationId}`, {
      data: {
        name: current.name,
        address: current.address,
        phone: current.phone ?? undefined,
        email: current.email ?? undefined,
        parentLocationId: current.parentLocationId ?? undefined,
        locationTypeId: current.locationTypeId,
        operatedByOrgUnitId: current.operatedByOrgUnitId ?? undefined,
        capabilities,
      },
      headers: { "If-Match": `"${current.version}"` },
    });
    if (!response.ok()) throw new Error(`PUT location → ${response.status()} ${await response.text()}`);
    return (await response.json()) as LocationView;
  }

  async listOrgUnits(organizationId: string): Promise<OrgUnitView[]> {
    return this.get(`/api/v1/organizations/${organizationId}/org-units`);
  }

  /** Any create through the same door the browser uses. */
  async create<T>(path: string, body: unknown): Promise<T> {
    return this.post<T>(path, body);
  }

  /** `GET /me` — the grants and the flag the screens decide from. */
  async me(): Promise<{
    superAdmin: boolean;
    userId: string;
    grants: { permission: string; scopeType: string; scopeId: string }[];
  }> {
    return this.get("/api/v1/me");
  }

  /** A read whose refusal is the point: the status only (a persona reading a document it may not see). */
  async status(path: string): Promise<number> {
    return (await this.http.get(`/api/backend${path}`)).status();
  }

  /** Every place of the organization (the administrator sees all of them). */
  async listLocations(organizationId: string): Promise<LocationView[]> {
    return this.get(`/api/v1/organizations/${organizationId}/locations`);
  }

  /** An org unit (region, area, branch…): who is responsible for places. */
  async createOrgUnit(
    organizationId: string,
    code: string,
    kind: string,
    name: string,
    parentOrgUnitId?: string,
  ): Promise<OrgUnitView> {
    return this.post("/api/v1/org-units", { organizationId, code, kind, name, parentOrgUnitId });
  }

  /** An approved purchase order for one line (the state goods can be received against). */
  async createApprovedPurchaseOrder(fields: {
    organizationId: string;
    supplierId: string;
    productId: string;
    uomId: string;
    quantity: string;
    unitCost: string;
  }): Promise<{ id: string; poNo: string }> {
    const { productId, uomId, quantity, unitCost, ...header } = fields;
    const draft = await this.post<{ id: string; poNo: string }>("/api/v1/purchase-orders", {
      ...header,
      occurredAt: new Date().toISOString(),
      lines: [{ productId, uomId, quantity, unitCost }],
    });
    await this.post(`/api/v1/purchase-orders/${draft.id}/approve`, {});
    return draft;
  }

  async createCustomer(
    organizationId: string,
    code: string,
    name: string,
    phone?: string,
  ): Promise<CustomerView> {
    return this.post("/api/v1/customers", { organizationId, code, name, phone, stage: "CUSTOMER" });
  }

  /** A shipping address for a customer, as the default; optionally already placed on the map. */
  async createCustomerAddress(
    customerId: string,
    line1: string,
    point?: { latitude: string; longitude: string },
  ): Promise<{ id: string; version: number }> {
    return this.post(`/api/v1/customers/${customerId}/addresses`, {
      addressType: "SHIPPING",
      address: { line1 },
      isDefault: true,
      point: point && { ...point, source: "MANUAL" },
    });
  }

  async createSupplier(organizationId: string, code: string, name: string): Promise<SupplierView> {
    return this.post("/api/v1/suppliers", { organizationId, code, name });
  }

  /** A DRAFT sales order for one line. */
  async createSalesOrder(fields: {
    organizationId: string;
    locationId: string;
    customerId: string;
    productId: string;
    uomId: string;
    quantity: string;
    unitPrice: string;
    /** The day the goods are wanted (`YYYY-MM-DD`); left out, the order is for its own day. */
    scheduledFor?: string;
  }): Promise<SalesOrderResponse> {
    const { productId, uomId, quantity, unitPrice, ...header } = fields;
    return this.post("/api/v1/sales-orders", {
      ...header,
      occurredAt: new Date().toISOString(),
      lines: [{ productId, uomId, quantity, unitPrice }],
    });
  }

  /** A standing order that delivers `quantity` of a product on one date (`DATE`), starting that day. */
  async createStandingOrderOn(fields: {
    organizationId: string;
    locationId: string;
    customerId: string;
    productId: string;
    uomId: string;
    quantity: string;
    date: string;
  }): Promise<{ id: string }> {
    const { productId, uomId, quantity, date, ...header } = fields;
    return this.post("/api/v1/recurring-order-templates", {
      ...header,
      startsOn: date,
      slots: [{ kind: "DATE", onDate: date, productId, uomId, quantity }],
    });
  }

  async createRole(
    organizationId: string,
    code: string,
    name: string,
    permissions: string[],
  ): Promise<{ id: string }> {
    return this.post(`/api/v1/roles?organizationId=${organizationId}`, { code, name, permissions });
  }

  async createUser(
    organizationId: string,
    username: string,
    displayName: string,
    password: string,
  ): Promise<{ id: string }> {
    return this.post(`/api/v1/users?organizationId=${organizationId}`, { username, displayName, password });
  }

  async assignRole(
    userId: string,
    roleId: string,
    scopeType: "ORGANIZATION" | "ORG_UNIT" | "LOCATION",
    scopeId: string,
  ): Promise<unknown> {
    return this.post(`/api/v1/users/${userId}/roles`, { roleId, scopeType, scopeId });
  }

  /** Opening stock for a product at a place, so an order can be confirmed and delivered. */
  async addStock(locationId: string, productId: string, quantity: string, unitCost: string): Promise<void> {
    await this.post("/api/v1/inventory/adjustments", {
      locationId,
      productId,
      quantity,
      unitCost,
      reasonCode: "OPENING_BALANCE",
      // An hour ago: a count made just afterwards reads the books as of its own moment, and opening stock must already be there.
      occurredAt: new Date(Date.now() - 3_600_000).toISOString(),
    });
  }

  async confirmSalesOrder(salesOrderId: string): Promise<unknown> {
    return this.post(`/api/v1/sales-orders/${salesOrderId}/confirm`, {});
  }

  /** The catalog (list) price of a product — what the sales order form suggests when the customer has none. */
  /** 1 `fromUomId` = `factor` × `toUomId` (a case is 12 pieces). */
  async createConversion(
    productId: string,
    fromUomId: string,
    toUomId: string,
    factor: string,
  ): Promise<void> {
    await this.post(`/api/v1/products/${productId}/conversions`, { fromUomId, toUomId, factor });
  }

  async setProductPrice(organizationId: string, productId: string, price: string): Promise<void> {
    const response = await this.http.put(`/api/backend/api/v1/products/${productId}/price`, {
      data: { organizationId, price },
      headers: { "Idempotency-Key": crypto.randomUUID() },
    });
    if (!response.ok()) throw new Error(`PUT price → ${response.status()} ${await response.text()}`);
  }

  /** A write whose refusal is the point of the test: returns the status and the body instead of throwing. */
  async tryPost(path: string, body: unknown = {}): Promise<{ status: number; text: string }> {
    const response = await this.http.post(`/api/backend${path}`, {
      data: body,
      headers: { "Idempotency-Key": crypto.randomUUID() },
    });
    return { status: response.status(), text: await response.text() };
  }

  private async get<T>(path: string): Promise<T> {
    const response = await this.http.get(`/api/backend${path}`);
    if (!response.ok()) throw new Error(`GET ${path} → ${response.status()} ${await response.text()}`);
    return (await response.json()) as T;
  }

  private async post<T>(path: string, body: unknown): Promise<T> {
    const response = await this.http.post(`/api/backend${path}`, {
      data: body,
      headers: { "Idempotency-Key": crypto.randomUUID() },
    });
    if (!response.ok()) {
      throw new Error(`POST ${path} → ${response.status()} ${await response.text()}`);
    }
    return (await response.json()) as T;
  }
}

/** A code no earlier run used: `E2E` + base-36 time + 2 random characters, within the 20-character limit. */
export function uniqueCode(prefix = "E2E"): string {
  const time = Date.now().toString(36).toUpperCase();
  const random = Math.random().toString(36).slice(2, 4).toUpperCase();
  return `${prefix}${time}${random}`.slice(0, 20);
}

import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Deliveries through the real backend, in a fresh organization with stock: deliver part of a confirmed
 * order from its page, the rest from the Deliveries list, then reverse one delivery.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
let order: { id: string; orderNo: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  const branch = await backend.createBranch(organization.id, "HQ", "Head office");
  const warehouse = await backend.createWarehouse(organization.id, "WH-A", "Main store");
  const customer = await backend.createCustomer(organization.id, uniqueCode("C"), "Test Shop");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Piece");
  const product = await backend.createProduct(organization.id, {
    code: uniqueCode("P"),
    name: "Milk",
    baseUomId: uom.id,
  });
  await backend.addStock(warehouse.id, product.id, "100", "40");
  const created = await backend.createSalesOrder({
    organizationId: organization.id,
    branchId: branch.id,
    warehouseId: warehouse.id,
    customerId: customer.id,
    productId: product.id,
    uomId: uom.id,
    quantity: "10",
    unitPrice: "70",
  });
  await backend.confirmSalesOrder(created.id);
  order = { id: created.id, orderNo: created.orderNo };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("the Sales menu opens a hub with both steps", async ({ page }) => {
  await page.goto(url("/"));
  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Sales" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Sales" })).toBeVisible();
  await expect(page.getByRole("link", { name: /Sales orders/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /Deliveries/ })).toBeVisible();
});

test("deliver part of a confirmed order from its page: pre-filled with what is open", async ({ page }) => {
  await page.goto(url(`/sales/orders/${order.id}`));
  await expect(page.getByText("Confirmed", { exact: true }).first()).toBeVisible();
  await page.getByRole("link", { name: "Deliver goods" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Deliver goods" })).toBeVisible();

  const milk = page.getByRole("group", { name: "Milk" });
  await expect(milk.getByLabel("Delivering now")).toHaveValue("10");
  await milk.getByLabel("Delivering now").fill("11"); // more than is open: refused before anything is sent
  await page.getByRole("button", { name: "Deliver goods" }).click();
  await expect(page.getByText("Only 10 still to deliver.")).toBeVisible();

  await milk.getByLabel("Delivering now").fill("4");
  await page.getByRole("button", { name: "Deliver goods" }).click();
  await page.waitForURL(/\/sales\/deliveries\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("heading", { level: 1, name: /^Delivery DLV-/ })).toBeVisible();

  await page.goto(url(`/sales/orders/${order.id}`));
  await expect(page.getByText("Partially delivered", { exact: true }).first()).toBeVisible();
});

test("deliver the rest from the Deliveries list: only the open quantity is offered", async ({ page }) => {
  await page.goto(url("/sales/deliveries"));
  await page.getByRole("link", { name: "Deliver goods" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Deliver goods" })).toBeVisible();
  await page.getByRole("link", { name: new RegExp(`^Deliver goods for ${order.orderNo}`) }).click();
  await expect(page.getByRole("group", { name: "Milk" }).getByLabel("Delivering now")).toHaveValue("6");
  await page.getByRole("button", { name: "Deliver goods" }).click();
  await page.waitForURL(/\/sales\/deliveries\/[0-9a-f-]{36}$/);

  await page.goto(url(`/sales/orders/${order.id}`));
  await expect(page.getByText("Delivered", { exact: true }).first()).toBeVisible();
  await expect(page.getByRole("link", { name: "Deliver goods" })).toHaveCount(0);
  await page.goto(url("/sales/deliveries/new"));
  await expect(page.getByText("No orders are waiting to be delivered.")).toBeVisible();
});

test("reverse the latest delivery: the order goes back to Partially delivered", async ({ page }) => {
  await page.goto(url(`/sales/orders/${order.id}`));
  await page.getByRole("link", { name: "View this order's deliveries" }).click();
  await expect(page).toHaveURL(/salesOrderId=/);
  await page.getByRole("link", { name: /^DLV-/ }).first().click();
  await page.getByRole("button", { name: "Reverse" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Reverse delivery" }).click();
  await expect(page.getByText(/^DLV-\d+ reversed$/)).toBeVisible(); // the toast: the reversal went through

  // The original now says it was reversed and no longer offers Reverse.
  await expect(page.getByText("Reversed", { exact: true }).first()).toBeVisible();
  await expect(page.getByRole("button", { name: "Reverse" })).toHaveCount(0);
  await expect(page.getByText("Reversed by")).toBeVisible();

  await page.goto(url(`/sales/orders/${order.id}`));
  await expect(page.getByText("Partially delivered", { exact: true }).first()).toBeVisible();
});

test("Inventory → Reservations lists the confirmed order's held stock, linked to the order", async ({
  page,
}) => {
  await page.goto(url("/inventory"));
  await page.getByRole("link", { name: /Reservations/ }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Reservations" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Sales order" }).first()).toBeVisible();
  await expect(page.getByRole("table").getByText("Active", { exact: true }).first()).toBeVisible();
  await page.getByLabel("Status").selectOption("RELEASED");
  await expect(page).toHaveURL(/status=RELEASED/);
  await expect(page.getByText("No reservations")).toBeVisible();
});

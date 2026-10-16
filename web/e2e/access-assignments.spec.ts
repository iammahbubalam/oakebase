import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Granting access (G3 slice 8) through the real backend: a role given at an org unit shows what it covers; a delegate who may assign
 * roles cannot assign one to themselves (R3) nor one with permissions they do not hold (R2) — each refused in plain words that never
 * name the permission.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let ids: { target: string; delegate: string };
const delegate = { name: uniqueCode("dlg").toLowerCase(), password: `Pw-${uniqueCode("x")}-9z!` };
const clerkRole = uniqueCode("CLK");
const bigRole = uniqueCode("BIG");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const north = await backend.createOrgUnit(org.id, "N", "REGION", "North");
  await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE", undefined, north.id);
  await backend.createLocation(
    org.id,
    "BR",
    "Back room",
    "STOCK_ROOM",
    (await backend.listLocations(org.id)).find((l) => l.code === "GUL")!.id,
  );
  await backend.createRole(org.id, clerkRole, "Counter clerk", ["SALES.READ"]);
  await backend.createRole(org.id, bigRole, "Stock adjuster", ["INVENTORY.ADJUST"]);
  const delegateRole = await backend.createRole(org.id, uniqueCode("DLG"), "Access delegate", [
    "IDENTITY.USER_READ",
    "IDENTITY.ROLE_READ",
    "IDENTITY.ROLE_ASSIGN",
    "SALES.READ",
  ]);
  const target = await backend.createUser(
    org.id,
    uniqueCode("tgt").toLowerCase(),
    "Target Person",
    "a-long-enough-password",
  );
  const dlg = await backend.createUser(org.id, delegate.name, "Delegate", delegate.password);
  await backend.assignRole(dlg.id, delegateRole.id, "ORGANIZATION", org.id);
  ids = { target: target.id, delegate: dlg.id };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("an administrator gives a role at an org unit: the picker says what it covers today, and the assignment is listed by name", async ({
  page,
}) => {
  await page.goto(url(`/users/${ids.target}`));
  await page.waitForLoadState("networkidle");
  await page.getByRole("button", { name: "Assign role" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Role/).selectOption({ label: `Counter clerk (${clerkRole})` });
  await dialog.getByLabel(/^Scope type/).selectOption("ORG_UNIT");
  const unit = dialog.getByLabel(/^Target org unit/);
  await expect(unit.locator("option", { hasText: "North (N)" })).toContainText("covers 2 places");
  await unit.selectOption({ label: "North (N) — covers 2 places" });
  await dialog.getByRole("button", { name: "Assign role" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(page.getByText("Org unit").first()).toBeVisible();
  await expect(page.getByText("North").first()).toBeVisible();
});

test.describe("a delegate who may assign roles", () => {
  test.use({ storageState: { cookies: [], origins: [] } });

  test.beforeEach(async ({ page }) => {
    await page.goto("/login");
    await page.getByLabel("Username").fill(delegate.name);
    await page.getByLabel("Password").fill(delegate.password);
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
  });

  test("cannot give a role to themselves: another administrator has to", async ({ page }) => {
    await page.goto(url(`/users/${ids.delegate}`));
    await page.waitForLoadState("networkidle");
    await page.getByRole("button", { name: "Assign role" }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel(/^Role/).selectOption({ label: `Counter clerk (${clerkRole})` });
    await dialog.getByRole("button", { name: "Assign role" }).click();
    await expect(dialog.getByText(/Another administrator has to assign this role/)).toBeVisible();
  });

  test("cannot give a role with permissions they do not hold — and the refusal never says which", async ({
    page,
  }) => {
    await page.goto(url(`/users/${ids.target}`));
    await page.waitForLoadState("networkidle");
    await page.getByRole("button", { name: "Assign role" }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel(/^Role/).selectOption({ label: `Stock adjuster (${bigRole})` });
    await dialog.getByRole("button", { name: "Assign role" }).click();
    await expect(
      dialog.getByText("You can only give a role whose permissions you hold at that place."),
    ).toBeVisible();
    await expect(dialog.getByText(/INVENTORY|ADJUST/)).toHaveCount(0);
  });
});

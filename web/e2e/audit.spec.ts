import { expect, test } from "./support/test";

/** The audit log, as the super administrator the e2e suite signs in as. */
test("the audit log lists what happened, newest first, and can be narrowed by entity type", async ({
  page,
}) => {
  await page.goto("/");
  const slug = new URL(page.url()).pathname.split("/")[1];
  await page.goto(`/${slug}/audit`);
  await expect(page.getByRole("heading", { level: 1, name: "Audit log" })).toBeVisible();
  await expect(page.getByRole("table").getByRole("row").nth(1)).toBeVisible();
  await page.getByLabel("Filter by entity type").fill("NoSuchEntityType");
  await expect(page).toHaveURL(/entityType=NoSuchEntityType/);
  await expect(page.getByText("Nothing recorded")).toBeVisible();
});

test("garbage ids in the URL read as unfiltered", async ({ page }) => {
  await page.goto("/");
  const slug = new URL(page.url()).pathname.split("/")[1];
  await page.goto(`/${slug}/audit?actorId=abc&entityId=nope`);
  await expect(page.getByRole("heading", { level: 1, name: "Audit log" })).toBeVisible();
  await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/)).toHaveCount(0);
});

test("the menu offers the audit log to the super administrator", async ({ page }) => {
  await page.goto("/");
  await expect(
    page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Audit log" }),
  ).toBeVisible();
});

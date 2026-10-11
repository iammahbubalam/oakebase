import { expect, test } from "./support/test";

/** My sessions marks the one in use (F-003). */
test("My sessions shows 'This device' for the session in use, first in the list", async ({ page }) => {
  await page.goto("/");
  const slug = new URL(page.url()).pathname.split("/")[1];
  await page.goto(`/${slug}/account/sessions`);
  await expect(page.getByRole("heading", { level: 1, name: "My sessions" })).toBeVisible();
  await expect(page.getByText("This device")).toHaveCount(1);
  await expect(page.getByRole("listitem").first()).toContainText("This device");
});

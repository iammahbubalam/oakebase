import { expect, test as setup } from "@playwright/test";
import { AUTH_STATE, e2eEnv } from "./support/env";

// Sign in once through the real login page, then every test starts signed in (storage state).
setup("sign in as the test administrator", async ({ page }) => {
  await page.goto("/login");
  await page.getByLabel("Username").fill(e2eEnv.username);
  await page.getByLabel("Password").fill(e2eEnv.password);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
  await page.context().storageState({ path: AUTH_STATE });
});

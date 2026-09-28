import { expect, test } from "@playwright/test";
import { e2eEnv } from "./support/env";

// Starts signed out: the whole sign-in → home → sign-out path through the real backend.
test.use({ storageState: { cookies: [], origins: [] } });

test("sign in, land in the organization, sign out", async ({ page }) => {
  await page.goto("/");
  await expect(page).toHaveURL(/\/login/);

  await page.getByLabel("Username").fill(e2eEnv.username);
  await page.getByLabel("Password").fill(e2eEnv.password);
  await page.getByRole("button", { name: "Sign in" }).click();

  await expect(page).toHaveURL(/\/[a-z0-9_-]+$/);
  const signedInUrl = page.url();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Welcome");
  await expect(
    page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Home" }),
  ).toBeVisible();

  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page).toHaveURL(/\/login/);
  // The session is gone for real: the page it was on now sends you to sign in.
  await page.goto(signedInUrl);
  await expect(page).toHaveURL(/\/login/);
});

test("a wrong password is refused with a message", async ({ page }) => {
  await page.goto("/login");
  await page.getByLabel("Username").fill(e2eEnv.username);
  await page.getByLabel("Password").fill("definitely-not-the-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText("The username or password is incorrect.")).toBeVisible();
  // The username stays, the password is cleared and focused for the next try.
  await expect(page.getByLabel("Username")).toHaveValue(e2eEnv.username);
  await expect(page.getByLabel("Password")).toHaveValue("");
  await expect(page.getByLabel("Password")).toBeFocused();
  await expect(page).toHaveURL(/\/login/);
});

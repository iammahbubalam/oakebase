import { defineConfig, devices } from "@playwright/test";
import { AUTH_STATE, e2eEnv } from "./e2e/support/env";

/**
 * End-to-end tests against the real Spring backend on a throwaway database (rule L3 — never mocks).
 * Start the backend and `pnpm dev` first (README → "End-to-end tests"), then `pnpm e2e`.
 */
export default defineConfig({
  testDir: "./e2e",
  outputDir: "./e2e/.results",
  // One worker: tests share one backend and one database; each owns its data (unique codes).
  workers: 1,
  fullyParallel: false,
  forbidOnly: true,
  retries: 0,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: [["list"], ["html", { outputFolder: "./e2e/.report", open: "never" }]],
  use: {
    baseURL: e2eEnv.baseURL,
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
    ...devices["Desktop Chrome"],
  },
  projects: [
    { name: "setup", testMatch: /auth\.setup\.ts/ },
    {
      name: "chromium",
      testIgnore: /auth\.setup\.ts/,
      dependencies: ["setup"],
      use: { storageState: AUTH_STATE },
    },
  ],
});

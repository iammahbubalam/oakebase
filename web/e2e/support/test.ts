import { test as base, expect } from "@playwright/test";

/**
 * `test` with one extra check on every test: the page must raise no Content-Security-Policy violation (W-079). A
 * violation means a screen loads or runs something the policy does not allow — which would also be blocked for the user.
 * A spec that triggers a violation on purpose imports from "@playwright/test" directly.
 */
export const test = base.extend<{ cspViolations: string[] }>({
  cspViolations: [
    async ({ page }, use) => {
      const violations: string[] = [];
      page.on("console", (message) => {
        if (/content security policy/i.test(message.text())) violations.push(message.text());
      });
      await use(violations);
      expect(violations, "Content-Security-Policy violations").toEqual([]);
    },
    { auto: true },
  ],
});

export { expect };

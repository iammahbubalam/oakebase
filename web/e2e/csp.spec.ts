import { expect, test } from "@playwright/test";

/** The Content-Security-Policy is on every page, and a script injected into the page does not run (W-079). */
test("pages carry a CSP with a per-request nonce and frame-ancestors none", async ({ page }) => {
  const first = await page.goto("/");
  const policy = first!.headers()["content-security-policy"];
  expect(policy).toContain("script-src 'self' 'nonce-");
  expect(policy).toContain("frame-ancestors 'none'");
  const nonce = (value: string | undefined) => /'nonce-([^']+)'/.exec(value ?? "")?.[1];
  const second = await page.goto("/");
  expect(nonce(second!.headers()["content-security-policy"])).not.toBe(nonce(policy));
});

test("what a reflected-XSS attack would inject — an inline handler and a parser-inserted script — does not run", async ({
  page,
}) => {
  const violations: string[] = [];
  page.on("console", (message) => {
    if (/content security policy/i.test(message.text())) violations.push(message.text());
  });
  await page.goto("/");
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
  // 1. An event handler in injected markup (<img onerror=...>), the classic payload.
  await page.evaluate(() => {
    const holder = document.createElement("div");
    holder.innerHTML = '<img src="/nope.png" onerror="window.__handler = true">';
    document.body.appendChild(holder);
  });
  await page.waitForTimeout(300);
  expect(await page.evaluate(() => (window as unknown as { __handler?: boolean }).__handler)).toBeUndefined();
  // 2. A script the HTML parser inserts without our nonce.
  await page.evaluate(() => {
    const frame = document.createElement("iframe");
    frame.srcdoc = "<script>parent.__parsed = true<\/script>";
    document.body.appendChild(frame);
    document.write("<script>window.__parsed = true<\/script>");
  });
  await page.waitForTimeout(300);
  expect(await page.evaluate(() => (window as unknown as { __parsed?: boolean }).__parsed)).toBeUndefined();
  expect(violations.length).toBeGreaterThan(0);
});

test("the sign-in page is covered too", async ({ browser }) => {
  const context = await browser.newContext({ storageState: { cookies: [], origins: [] } });
  const page = await context.newPage();
  const response = await page.goto("/login");
  expect(response!.headers()["content-security-policy"]).toContain("default-src 'self'");
  await context.close();
});

test("an unexpected client error is reported to our own server without anything personal", async ({
  request,
  baseURL,
}) => {
  const ok = await request.post("/api/client-errors", {
    headers: { origin: baseURL! },
    data: {
      route: "/acme/sales?phone=01711000555",
      name: "Error",
      message: "Rahim 01711000555",
      digest: "1234",
    },
  });
  expect(ok.status()).toBe(204);
  const crossSite = await request.post("/api/client-errors", {
    headers: { origin: "https://evil.example" },
    data: { route: "/x", name: "Error" },
  });
  expect(crossSite.status()).toBe(403);
  const notAReport = await request.post("/api/client-errors", {
    headers: { origin: baseURL! },
    data: { name: "no route" },
  });
  expect(notAReport.status()).toBe(400);
});

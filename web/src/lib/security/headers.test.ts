import { describe, expect, it } from "vitest";
import nextConfig from "../../../next.config";

describe("the baseline security headers", () => {
  it("allow location for this site only (the customer map's 'Use my current location'); everything else powerful stays off", async () => {
    const [rule] = (await nextConfig.headers?.()) ?? [];
    const policy = rule?.headers.find((h) => h.key === "Permissions-Policy")?.value ?? "";
    expect(policy).toContain("geolocation=(self)");
    for (const feature of ["camera", "microphone", "payment", "usb"])
      expect(policy).toContain(`${feature}=()`);
    expect(policy).not.toMatch(/=\*/); // nothing is open to every origin
  });
});

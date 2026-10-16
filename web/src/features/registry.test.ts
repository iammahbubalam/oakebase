import { existsSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { FEATURE_DEPENDENCIES } from "../../features.config.mjs";
import type { AreaManifest } from "@/components/shell/menu";
import { AREAS, MENU, visibleMenu } from "./registry";

// Every area folder with a manifest on disk — so an area added without a registry line fails here.
const folders = readdirSync(__dirname, { withFileTypes: true })
  .filter((entry) => entry.isDirectory() && existsSync(join(__dirname, entry.name, "manifest.ts")))
  .map((entry) => entry.name)
  .sort();
const load = async (area: string) =>
  ((await import(`./${area}/manifest.ts`)) as { manifest: AreaManifest }).manifest;

describe("feature registry", () => {
  it("lists every area that has a manifest", () => {
    expect(folders.length).toBeGreaterThan(0);
    expect(AREAS.map((a) => a.area).sort()).toEqual(folders);
  });

  it("names each manifest after its folder, and only areas features.config.mjs knows", async () => {
    for (const folder of folders) {
      const manifest = await load(folder);
      expect(manifest.area).toBe(folder);
      expect(AREAS).toContain(manifest);
      expect(Object.keys(FEATURE_DEPENDENCIES)).toContain(folder);
    }
  });

  it("gives every menu entry a unique absolute href", () => {
    const hrefs = MENU.map((e) => e.href);
    expect(new Set(hrefs).size).toBe(hrefs.length);
    for (const href of hrefs) expect(href).toMatch(/^\/[a-z0-9/-]*$/);
  });
});

describe("visibleMenu", () => {
  const base = {
    userId: "u",
    displayName: "U",
    organization: { id: "o1", code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
    structure: null,
  };

  it("shows a store clerk only what they hold somewhere, plus Home", () => {
    const hrefs = visibleMenu(
      {
        ...base,
        superAdmin: false,
        grants: [{ permission: "INVENTORY.READ", scopeType: "LOCATION", scopeId: "w1" }],
      },
      "o1",
    ).map((e) => e.href);
    expect(hrefs).toEqual(["/", "/inventory"]);
  });

  it("an entry with several permissions shows to anyone holding any one of them — a place manager reaches Organization without a company-level grant", () => {
    const placeManager = {
      ...base,
      superAdmin: false,
      grants: [{ permission: "ORGANIZATION.LOCATION_READ", scopeType: "LOCATION", scopeId: "w1" }],
    } as const;
    const hrefs = visibleMenu(placeManager, "o1").map((e) => e.href);
    expect(hrefs).toContain("/organization");
    expect(visibleMenu({ ...placeManager, grants: [] }, "o1").map((e) => e.href)).not.toContain(
      "/organization",
    );
  });

  it("shows a super admin everything", () => {
    expect(visibleMenu({ ...base, superAdmin: true, grants: [] }, "o-any")).toEqual(MENU);
  });
});

describe("super-administrator-only entries", () => {
  const base = { userId: "u", displayName: "x", organization: null, grants: [], structure: null } as const;

  it("the audit log is in the menu, marked super-admin only", () => {
    expect(MENU.find((e) => (e.href as string) === "/audit")?.superAdminOnly).toBe(true);
  });

  it("an ordinary user never sees it; a super administrator does", () => {
    expect(
      visibleMenu({ ...base, superAdmin: false }, "o").some((e) => (e.href as string) === "/audit"),
    ).toBe(false);
    expect(visibleMenu({ ...base, superAdmin: true }, "o").some((e) => (e.href as string) === "/audit")).toBe(
      true,
    );
  });

  it("every menu entry opens a page that exists (a typo in a manifest is caught here, not by a user)", () => {
    const missing = MENU.filter(
      (entry) =>
        entry.href !== "/" && !existsSync(join(process.cwd(), "src/app/(app)/[org]", entry.href, "page.tsx")),
    ).map((entry) => entry.href);
    expect(missing).toEqual([]);
  });
});

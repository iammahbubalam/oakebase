import { readFileSync, readdirSync, statSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * Every backend error code a screen names (as the key of an `*_ERROR_FIELDS` table, or in a mutation's `alreadyDone`) must exist in
 * the backend's generated catalog (`docs/core/api/error-catalog.md`). A code the backend renamed — `STOCK_POINT_*` became
 * `LOCATION_*` — would otherwise sit in a table forever and never match, and the person would get a banner instead of the field.
 */
const CATALOG = readFileSync(join(__dirname, "../../../docs/core/api/error-catalog.md"), "utf8");
const KNOWN = new Set([...CATALOG.matchAll(/^\| `([A-Z_]+\.[A-Z_0-9]+)` \|/gm)].map((m) => m[1]!));

function sources(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) return sources(path);
    return /(schemas|mutations)\.ts$/.test(name) ? [path] : [];
  });
}

describe("error codes named in the screens", () => {
  it("the catalog is readable", () => {
    expect(KNOWN.size).toBeGreaterThan(100);
  });

  it("every one exists in the backend's catalog", () => {
    const unknown: string[] = [];
    for (const file of sources(__dirname)) {
      const text = readFileSync(file, "utf8");
      for (const match of text.matchAll(/"((?:[A-Z]+)\.[A-Z_0-9]+)"/g)) {
        const code = match[1]!;
        // Permissions (`SALES.READ`) and web-only codes are not error codes.
        if (code.startsWith("WEB.") || !/_/.test(code.split(".")[1]!)) continue;
        if (!KNOWN.has(code)) unknown.push(`${file.replace(__dirname, "features")}: ${code}`);
      }
    }
    expect(unknown).toEqual([]);
  });
});

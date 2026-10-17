import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * H-5: a picker or a filter over a table that grows (customers, suppliers, products) asks the server for what was typed; it never
 * reads the whole table. The whole-table helper `allPages` is for short lists (units, categories, accounts, roles) — so no file
 * may use it on these three endpoints, and none may ask them for a page of 200 to fill a box.
 */
const ROOT = join(process.cwd(), "src");
const GROWING = /\/api\/v1\/(customers|suppliers|products)"/;

function sourceFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) return name === "generated" ? [] : sourceFiles(path);
    return /\.(ts|tsx)$/.test(name) && !/\.test\.tsx?$/.test(name) ? [path] : [];
  });
}

describe("no picker reads a whole customer, supplier or product table", () => {
  const files = sourceFiles(ROOT);

  it("finds the sources (the scan itself works)", () => {
    expect(files.length).toBeGreaterThan(300);
  });

  it("no file combines allPages with these endpoints", () => {
    const offenders = files.filter((file) => {
      const source = readFileSync(file, "utf8");
      return /\ballPages\b/.test(source) && GROWING.test(source);
    });
    expect(offenders.map((f) => f.slice(ROOT.length + 1))).toEqual([]);
  });

  it("no file asks these endpoints for a page of 200", () => {
    const offenders = files.filter((file) => {
      const source = readFileSync(file, "utf8");
      return /GET\("\/api\/v1\/(customers|suppliers|products)",\s*\{[^}]*limit: 200/.test(source);
    });
    expect(offenders.map((f) => f.slice(ROOT.length + 1))).toEqual([]);
  });
});

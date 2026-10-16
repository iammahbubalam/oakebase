import { readFileSync, readdirSync, statSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * A button is decided from a person's *grants* (permission + place), never from the flat `permissions` list `/me` also returns: that
 * list is scope-blind, so a button decided from it would show where the server refuses (guide §3.7). The flat list is for hiding a
 * whole menu section at most — and this app does not even keep it: the `Session` has no such field. This test keeps it that way.
 */
const SRC = join(__dirname, "..");

function sources(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) return name === "generated" ? [] : sources(path);
    return /\.(ts|tsx)$/.test(name) && !/\.test\.(ts|tsx)$/.test(name) ? [path] : [];
  });
}

describe("no decision from the flat permission list", () => {
  it("nothing reads `permissions` off the session, the `/me` answer or a user", () => {
    const offenders = sources(SRC).flatMap((file) => {
      const text = readFileSync(file, "utf8");
      return [...text.matchAll(/\b(?:session|me|user|currentUser|workspace\.data)\.permissions\b/g)].map(
        (m) => `${file.replace(SRC, "src")}: ${m[0]}`,
      );
    });
    expect(offenders).toEqual([]);
  });

  it("the Session type carries grants and a structure, and no flat list", () => {
    const text = readFileSync(join(SRC, "domain", "access.ts"), "utf8");
    const session = text.slice(text.indexOf("export type Session"), text.indexOf("export type ScopeType"));
    expect(session).toMatch(/grants:/);
    expect(session).not.toMatch(/\bpermissions\b\s*:/);
  });
});

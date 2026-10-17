import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * A loader that fetches one record by id must refuse another organization's record (rule F5/16): either by
 * comparing `organizationId` itself, or because the backend scopes the call by the `organizationId` query
 * parameter it sends. A new detail loader without either fails here, so the rule does not depend on remembering it.
 * (The behaviour of each existing check is proven in `org-scope.test.ts`.)
 */
const ROOT = `${join(process.cwd(), "src", "features")}/`;

/**
 * Loaders with nothing to compare, each with its reason. Adding to this list is a decision, not a convenience.
 * - `loadCompany`: the id *is* the organization.
 * - customer/supplier addresses, contacts and interactions: sub-lists of a parent that the same page loads, and checks, in the
 *   same render; the page shows the parent's refusal and discards these (`customers/[id]`, `suppliers/[id]`).
 */
const ALLOWED = new Set([
  "organization/company/loaders.ts#loadCompany",
  "accounting/accounts/loaders.ts#loadAccountBalance", // the account page loads the account first (`loadAccount`, organization-checked) and shows only its refusal
  "customer/customers/loaders.ts#loadCustomerAddresses",
  "customer/customers/loaders.ts#loadCustomerContacts",
  "customer/customers/loaders.ts#loadCustomerInteractions",
  "supplier/suppliers/loaders.ts#loadSupplierAddresses",
  "supplier/suppliers/loaders.ts#loadSupplierContacts",
]);

function loaderFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) return loaderFiles(path);
    return name === "loaders.ts" ? [path] : [];
  });
}

function exportedFunctions(source: string) {
  const starts = [...source.matchAll(/^export (?:async )?function (\w+)/gm)];
  return starts.map((m, i) => ({
    name: m[1]!,
    body: source.slice(m.index, starts[i + 1]?.index ?? source.length),
  }));
}

/** A record addressed by id (`{id}`, `{customerId}`…). `{organizationId}` is the scope itself, not a record. */
const byIdCall = /serverApi\.GET\(\s*"[^"]*\{(?!organizationId\})\w*[iI]d\}/;
const scoped = /organizationId !== organizationId|query: \{[^}]*organizationId/;

describe("every loader that reads one record by id is organization-scoped", () => {
  const files = loaderFiles(ROOT);

  it("finds the loaders (the scan itself works)", () => {
    expect(files.length).toBeGreaterThan(15);
  });

  for (const file of files) {
    const relative = file.slice(ROOT.length);
    for (const fn of exportedFunctions(readFileSync(file, "utf8"))) {
      if (!byIdCall.test(fn.body)) continue;
      it(`${relative} ${fn.name}`, () => {
        if (ALLOWED.has(`${relative}#${fn.name}`)) return;
        expect(scoped.test(fn.body), `${fn.name} reads a record by id without an organization check`).toBe(
          true,
        );
      });
    }
  }
});

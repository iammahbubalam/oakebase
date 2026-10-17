import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * Audit M-5: a form whose date defaults to "now" must take the moment when Save is pressed, not when the page opened (a counter
 * screen opened at 09:00 records its 12:30 sale as 09:00). Any form component that submits through `useSubmitForm` and whose
 * feature's `schemas.ts` defaults a field with `nowLocalInput` must pass `stampNow`.
 */
const ROOT = join(process.cwd(), "src", "features");
const files = (dir: string): string[] =>
  readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? files(path) : name.endsWith(".client.tsx") ? [path] : [];
  });

/** Forms in a feature that has a dated form, but which have no "now" field of their own. */
const NO_NOW_FIELD = new Set([
  "inventory/counts/components/count-sheet.client.tsx", // the count's own time was set when it was opened; the sheet edits quantities
  "sales/orders/components/price-line-button.client.tsx", // prices one line of an existing order
]);

describe("forms that default a date to now take it at Save", () => {
  const forms = files(ROOT).filter((f) => readFileSync(f, "utf8").includes("useSubmitForm("));
  const dated = forms.filter((f) => {
    const schemas = join(dirname(f), "..", "schemas.ts");
    return existsSync(schemas) && readFileSync(schemas, "utf8").includes("nowLocalInput(");
  });

  it("finds the forms (the scan itself works)", () => {
    expect(forms.length).toBeGreaterThan(30);
    expect(dated.length).toBeGreaterThan(10);
  });

  it("every one of them passes stampNow", () => {
    const missing = dated.filter(
      (f) => !NO_NOW_FIELD.has(f.slice(ROOT.length + 1)) && !readFileSync(f, "utf8").includes("stampNow"),
    );
    expect(missing.map((f) => f.slice(ROOT.length + 1))).toEqual([]);
  });
});

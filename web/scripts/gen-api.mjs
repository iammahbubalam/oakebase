#!/usr/bin/env node
// Generates src/generated/schema.d.ts from the backend's OpenAPI spec.
//
//   pnpm gen:api                 — from a running backend (OAKEBASE_API_URL, default :8080)
//   pnpm gen:api --from file.json — from a saved spec
//   pnpm gen:api --check          — fail if the committed file differs from the committed spec
//
// The spec is committed as src/generated/openapi.json next to the types, so CI and anyone without
// Java running can build the web app and see exactly what changed in the contract.
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync, mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const args = process.argv.slice(2);
const check = args.includes("--check");
const fromIdx = args.indexOf("--from");
const specPath = "src/generated/openapi.json";
const typesPath = "src/generated/schema.d.ts";

async function fetchSpec() {
  const base = (process.env.OAKEBASE_API_URL ?? "http://localhost:8080").replace(/\/+$/, "");
  const res = await fetch(`${base}/v3/api-docs`);
  if (!res.ok) throw new Error(`GET ${base}/v3/api-docs → ${res.status}. Is the backend running?`);
  return JSON.stringify(await res.json(), null, 2) + "\n";
}

function generate(fromSpec, outFile) {
  execFileSync("pnpm", ["exec", "openapi-typescript", fromSpec, "-o", outFile], { stdio: "inherit" });
  // The repo's own style (the temp file lives outside the repo) and not the ignore list (src/generated is ignored,
  // which would make this a silent no-op): both the committed file and the check's temp file are formatted the same way.
  execFileSync(
    "pnpm",
    ["exec", "prettier", "--config", ".prettierrc.json", "--ignore-path", "/dev/null", "--write", outFile],
    { stdio: "ignore" },
  );
}

if (check) {
  const tmp = join(mkdtempSync(join(tmpdir(), "oke-api-")), "schema.d.ts");
  generate(specPath, tmp);
  if (readFileSync(tmp, "utf8") !== readFileSync(typesPath, "utf8")) {
    console.error(`${typesPath} is out of date with ${specPath}. Run: pnpm gen:api --from ${specPath}`);
    process.exit(1);
  }
  console.log("API types are up to date.");
} else {
  if (fromIdx >= 0) {
    const src = args[fromIdx + 1];
    if (src !== specPath) writeFileSync(specPath, readFileSync(src, "utf8"));
  } else {
    writeFileSync(specPath, await fetchSpec());
  }
  generate(specPath, typesPath);
  console.log(`Wrote ${specPath} and ${typesPath}`);
}

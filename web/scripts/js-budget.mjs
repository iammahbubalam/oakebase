#!/usr/bin/env node
// Client JavaScript per page, after `next build` (W-077, rule I2: measure before optimising).
//
// For each page, the chunks it loads are the framework's root files (`build-manifest.json` rootMainFiles)
// plus every chunk its client-reference manifest lists (the page, its layouts and the client components they
// use). The size is the gzip size of the distinct files. A page over its budget fails the check with a table.
//
//   pnpm build && pnpm budget            # fail when a page is over budget
//   pnpm budget --all                    # print every page, not only the worst
//
// Budgets (KiB gzip, total per page) are in BUDGETS below; the reasoning is in docs/web/architecture/performance.md.
import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { join, relative } from "node:path";
import { gzipSync } from "node:zlib";

const ROOT = new URL("..", import.meta.url).pathname;
const NEXT = join(ROOT, ".next");
const KIB = 1024;

/** Total gzip KiB a page may load, by type. Raise one only with a stated reason in performance.md. */
export const BUDGETS = { login: 240, simple: 280, list: 300, form: 320 };

/** Which budget a route falls under. Forms are what people type into; login is the unauthenticated page. */
export function pageType(route) {
  if (route.endsWith("/login")) return "login";
  if (/\/(new|edit|quick-sale|standing-order|prices)$/.test(route)) return "form";
  if (/\/(\[id\]|accounting|sales|purchasing|inventory|organization|users|catalog)$/.test(route))
    return "simple";
  return "list";
}

function walk(dir, out = []) {
  for (const name of readdirSync(dir)) {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) walk(path, out);
    else if (name === "page_client-reference-manifest.js") out.push(path);
  }
  return out;
}

const gzipCache = new Map();
function gzipSize(chunk) {
  const file = join(NEXT, chunk.replace(/^\/_next\//, ""));
  if (!existsSync(file)) return 0;
  if (!gzipCache.has(file)) gzipCache.set(file, gzipSync(readFileSync(file)).length);
  return gzipCache.get(file);
}

export function measure() {
  if (!existsSync(join(NEXT, "build-manifest.json"))) {
    throw new Error("No build found: run `pnpm build` first.");
  }
  const root = JSON.parse(readFileSync(join(NEXT, "build-manifest.json"), "utf8")).rootMainFiles ?? [];
  const rows = [];
  for (const manifest of walk(join(NEXT, "server", "app"))) {
    const text = readFileSync(manifest, "utf8");
    const route =
      "/" +
      relative(join(NEXT, "server", "app"), manifest)
        .replace(/\/?page_client-reference-manifest\.js$/, "")
        .replace(/\([^)]*\)\/?/g, "");
    const chunks = new Set(root.map((f) => "/_next/" + f));
    for (const match of text.matchAll(/"\/_next\/static\/[^"]+\.js"/g)) chunks.add(JSON.parse(match[0]));
    const total = [...chunks].reduce((sum, chunk) => sum + gzipSize(chunk), 0);
    rows.push({
      route: route === "/" ? "/" : route.replace(/\/$/, ""),
      chunks: chunks.size,
      kib: total / KIB,
    });
  }
  return rows.sort((a, b) => b.kib - a.kib);
}

function main() {
  const rows = measure().map((r) => ({ ...r, type: pageType(r.route), budget: BUDGETS[pageType(r.route)] }));
  const over = rows.filter((r) => r.kib > r.budget);
  const show = process.argv.includes("--all") ? rows : rows.slice(0, 12);
  const pad = (s, n) => String(s).padEnd(n);
  console.log(`${pad("page", 52)}${pad("type", 8)}${pad("chunks", 8)}${pad("KiB gzip", 10)}budget`);
  for (const r of show) {
    console.log(
      `${pad(r.route, 52)}${pad(r.type, 8)}${pad(r.chunks, 8)}${pad(r.kib.toFixed(1), 10)}${r.budget}${r.kib > r.budget ? "  OVER" : ""}`,
    );
  }
  console.log(`\n${rows.length} pages measured, ${over.length} over budget.`);
  if (over.length > 0) {
    console.error(
      "\nOver budget:\n" +
        over.map((r) => `  ${r.route}: ${r.kib.toFixed(1)} KiB > ${r.budget} KiB (${r.type})`).join("\n"),
    );
    process.exit(1);
  }
}

if (import.meta.url === `file://${process.argv[1]}`) main();

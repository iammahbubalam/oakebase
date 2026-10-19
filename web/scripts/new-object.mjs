#!/usr/bin/env node
// Creates a new business object in the fixed shape (docs/web/architecture/folder-structure.md).
//
//   pnpm new:object <area>/<object> --view <XxxView> [--route /path] [--title "Label"] [--dry-run]
//   pnpm new:object:check        — generate a probe object, lint + type-check + test it, remove it
//
// Example: pnpm new:object catalog/categories --view CategoryView
//
// Writes scripts/templates/object/feature/* into src/features/<area>/<object>/ and route/* into the
// object's route folder, exports the page from the area's index.ts, and formats what it wrote. It
// never overwrites a file. The area map and the route root come from features.config.mjs, the same
// file eslint.config.mjs reads, so the generator cannot produce what the rules forbid.
import { execFileSync } from "node:child_process";
import {
  appendFileSync,
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  rmSync,
  statSync,
  writeFileSync,
} from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { AREAS, ROUTE_ROOT } from "../features.config.mjs";

const WEB = join(dirname(fileURLToPath(import.meta.url)), "..");
const TEMPLATES = join(WEB, "scripts/templates/object");
const SPEC = join(WEB, "src/generated/openapi.json");

function fail(message) {
  console.error(`new:object: ${message}`);
  process.exit(1);
}

function parseArgs(argv) {
  const options = { dryRun: false, check: false };
  const positional = [];
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--dry-run") options.dryRun = true;
    else if (arg === "--check") options.check = true;
    else if (["--view", "--route", "--title"].includes(arg)) options[arg.slice(2)] = argv[++i];
    else if (arg.startsWith("--")) fail(`unknown option ${arg}`);
    else positional.push(arg);
  }
  return { ...options, target: positional[0] };
}

const words = (kebab) => kebab.split("-");
const pascal = (kebab) =>
  words(kebab)
    .map((w) => w[0].toUpperCase() + w.slice(1))
    .join("");
const camel = (kebab) => pascal(kebab)[0].toLowerCase() + pascal(kebab).slice(1);
const sentence = (kebab) => {
  const text = words(kebab).join(" ");
  return text[0].toUpperCase() + text.slice(1);
};

/** Validates the request against the area map and the OpenAPI spec, and returns the placeholders. */
function resolve({ target, view, route, title }) {
  if (!target || !target.includes("/")) fail("usage: pnpm new:object <area>/<object> --view <XxxView>");
  const [area, object, ...rest] = target.split("/");
  if (rest.length) fail(`"${target}": one area and one object, e.g. catalog/categories`);
  if (!AREAS.includes(area))
    fail(
      `unknown area "${area}". Areas: ${AREAS.join(", ")}. A new area goes into features.config.mjs first.`,
    );
  if (!/^[a-z][a-z0-9]*(-[a-z0-9]+)*$/.test(object))
    fail(`object "${object}" must be kebab-case, e.g. tax-codes`);

  if (!view) fail("--view is required: the backend view one row comes from, e.g. --view CategoryView");
  const schemas = JSON.parse(readFileSync(SPEC, "utf8")).components?.schemas ?? {};
  if (!schemas[view]) {
    const near = Object.keys(schemas).filter(
      (name) => name.endsWith("View") && name.toLowerCase().includes(object.slice(0, 4)),
    );
    fail(
      `no schema "${view}" in src/generated/openapi.json.${near.length ? ` Did you mean: ${near.join(", ")}?` : ""}`,
    );
  }
  if (!schemas[view].required?.includes("id"))
    fail(`${view} has no required "id" — a list of it is not an object screen; write it by hand.`);

  const routePath = route ?? `/${area}/${object}`;
  if (!/^(\/[a-z0-9]+(-[a-z0-9]+)*)+$/.test(routePath))
    fail(`route "${routePath}" must look like /catalog/categories`);

  return {
    area,
    object,
    Object: pascal(object),
    objectCamel: camel(object),
    title: title ?? sentence(object),
    View: view,
    Entity: view.replace(/View$/, ""),
    route: routePath,
    routeDir: join(ROUTE_ROOT, routePath),
  };
}

const fill = (text, vars) =>
  text.replace(/\{\{(\w+)\}\}/g, (match, key) => {
    if (!(key in vars)) fail(`template placeholder ${match} is unknown`);
    return vars[key];
  });

function walk(dir) {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? walk(path) : [path];
  });
}

/** Every file to write: [destination relative to web/, contents]. */
function plan(vars) {
  const files = [];
  const add = (templateRoot, destRoot) => {
    for (const path of walk(join(TEMPLATES, templateRoot)).filter((p) => p.endsWith(".tmpl"))) {
      const rel = relative(join(TEMPLATES, templateRoot), path).replace(/\.tmpl$/, "");
      files.push([join(destRoot, fill(rel, vars)), fill(readFileSync(path, "utf8"), vars)]);
    }
  };
  add("feature", `src/features/${vars.area}/${vars.object}`);
  add("route", vars.routeDir);
  return files;
}

const exportLine = (vars) =>
  `export { ${vars.Object}Page } from "./${vars.object}/components/${vars.object}-page";\n`;

/** The first missing directory on the way to `path` — what cleanup must remove. */
function firstMissingDir(path) {
  let dir = dirname(path);
  let missing = null;
  while (!existsSync(join(WEB, dir))) {
    missing = dir;
    dir = dirname(dir);
  }
  return missing;
}

/** Writes the object. Returns what it created and changed, so --check can undo it exactly. */
function generate(vars, { dryRun }) {
  const files = plan(vars);
  const clash = files.map(([dest]) => dest).filter((dest) => existsSync(join(WEB, dest)));
  if (clash.length) fail(`refusing to overwrite:\n  ${clash.join("\n  ")}`);

  const index = `src/features/${vars.area}/index.ts`;
  const indexBefore = existsSync(join(WEB, index)) ? readFileSync(join(WEB, index), "utf8") : null;
  const manifest = `src/features/${vars.area}/manifest.ts`;

  if (dryRun) {
    for (const [dest] of files) console.log(`  would write ${dest}`);
    console.log(`  would ${indexBefore === null ? "create" : "extend"} ${index}`);
    return null;
  }

  const createdDirs = new Set(files.map(([dest]) => firstMissingDir(dest)).filter(Boolean));
  for (const [dest, text] of files) {
    mkdirSync(join(WEB, dirname(dest)), { recursive: true });
    writeFileSync(join(WEB, dest), text);
  }
  if (indexBefore === null)
    writeFileSync(
      join(WEB, index),
      `// Public, browser-safe surface of the ${vars.area} area (folder-structure.md).\n`,
    );
  appendFileSync(join(WEB, index), exportLine(vars));

  const written = [...files.map(([dest]) => dest), index];
  execFileSync("pnpm", ["exec", "prettier", "--write", ...written], { cwd: WEB, stdio: "ignore" });

  return { vars, written, createdDirs: [...createdDirs], index, indexBefore, manifest };
}

function report(result) {
  const { vars, written, manifest } = result;
  console.log(`Created ${vars.area}/${vars.object}:`);
  for (const file of written) console.log(`  ${file}`);
  const hasEntry =
    existsSync(join(WEB, manifest)) && readFileSync(join(WEB, manifest), "utf8").includes(`"${vars.route}"`);
  console.log(`
Next:
  1. ${hasEntry ? `${manifest} already has the "${vars.route}" menu entry.` : `Add the menu entry to ${manifest}:\n       { href: "${vars.route}", label: "${vars.title}", icon: "…", permission: "…", description: "…" }`}
  2. mappers.ts: the columns the screen shows (and a test line for each).
  3. pnpm check, then open /<organization>${vars.route} in the browser.`);
}

/** Undoes generate() exactly: removes new files and directories, restores the area's index.ts. */
function undo(result) {
  const { written, createdDirs, index, indexBefore } = result;
  for (const dir of createdDirs) rmSync(join(WEB, dir), { recursive: true, force: true });
  for (const file of written) if (file !== index) rmSync(join(WEB, file), { force: true });
  if (indexBefore === null) rmSync(join(WEB, index), { force: true });
  else writeFileSync(join(WEB, index), indexBefore);
}

/** Generates a probe object and proves the templates pass lint, types and their own test. */
function selfTest() {
  const vars = resolve({ target: "catalog/zz-probe", view: "CategoryView" });
  const result = generate(vars, { dryRun: false });
  let passed = false;
  try {
    const run = (cmd, args) => execFileSync("pnpm", ["exec", cmd, ...args], { cwd: WEB, stdio: "inherit" });
    run("eslint", ["--max-warnings=0", ...result.written]);
    run("next", ["typegen"]); // PageProps / LayoutProps are generated into .next/types: absent on a clean checkout (CI)
    run("tsc", ["--noEmit"]);
    run("vitest", ["run", `src/features/${vars.area}/${vars.object}`]);
    run("prettier", ["--check", ...result.written]);
    passed = true;
  } catch {
    // reported below, after the probe is removed (fail() exits, so it must not run inside try)
  } finally {
    undo(result);
  }
  if (!passed) fail("the templates in scripts/templates/object produce code that fails the checks above.");
  console.log("new:object templates generate code that passes lint, types, tests and format.");
}

const args = parseArgs(process.argv.slice(2));
if (args.check) selfTest();
else {
  const result = generate(resolve(args), args);
  if (result) report(result);
}

import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import oakebase from "./eslint/oakebase-plugin.mjs";
import { AREAS, FEATURE_DEPENDENCIES } from "./features.config.mjs";

// ---------------------------------------------------------------------------------------------
// Architecture rules (docs/web/architecture/folder-structure.md and rules.md). Import direction uses
// the `import/` plugin eslint-config-next already registers; the rest are our own small rules in
// eslint/oakebase-plugin.mjs — no new dependency (ADR-011). A broken rule fails `pnpm lint`;
// `pnpm lint:fixtures` proves each one still fires. The area map lives in features.config.mjs.
// ---------------------------------------------------------------------------------------------

const SRC = "./src";
const FEATURES = AREAS;

/** Layers, top to bottom. A layer may import only layers below it (and itself). */
const layerZones = [
  // Nothing imports routes.
  { target: `${SRC}/!(app)/**/*`, from: `${SRC}/app`, message: "Nothing imports from app/ (routes only)." },
  // Features are imported by routes (and by other features through their public entry points).
  ...["components", "data", "lib", "domain", "generated"].map((layer) => ({
    target: `${SRC}/${layer}`,
    from: `${SRC}/features`,
    message: `${layer}/ sits below features/ and must not import them (folder-structure.md).`,
  })),
  // components/patterns → components/shell → components/ui
  {
    target: `${SRC}/components/shell`,
    from: `${SRC}/components/patterns`,
    message: "shell sits below patterns.",
  },
  {
    target: `${SRC}/components/ui`,
    from: `${SRC}/components/patterns`,
    message: "ui primitives know nothing of patterns.",
  },
  {
    target: `${SRC}/components/ui`,
    from: `${SRC}/components/shell`,
    message: "ui primitives know nothing of the shell.",
  },
  {
    target: `${SRC}/components/ui`,
    from: `${SRC}/data`,
    message: "ui primitives do not talk to the backend.",
  },
  // data → lib → domain → generated
  ...["data", "lib", "domain", "generated"].map((layer) => ({
    target: `${SRC}/${layer}`,
    from: `${SRC}/components`,
    message: `${layer}/ sits below components/.`,
  })),
  { target: `${SRC}/lib`, from: `${SRC}/data`, message: "lib/ sits below data/ (data → lib → domain)." },
  { target: `${SRC}/domain`, from: `${SRC}/data`, message: "domain/ is pure: no backend access." },
  { target: `${SRC}/domain`, from: `${SRC}/lib`, message: "domain/ is pure: no infrastructure." },
];

/** A feature may not import features outside its backend dependency list. */
const featureZones = FEATURES.map((feature) => ({
  target: `${SRC}/features/${feature}`,
  from: FEATURES.filter((other) => other !== feature && !FEATURE_DEPENDENCIES[feature].includes(other)).map(
    (other) => `${SRC}/features/${other}`,
  ),
  message: `features/${feature} may use only: ${FEATURE_DEPENDENCIES[feature].join(", ") || "no other feature"} (CLAUDE.md module map).`,
})).filter((zone) => zone.from.length > 0);

const entryPointOnly = (allowed) => [
  "error",
  {
    patterns: [
      {
        regex: `^@/features/[^/]+/(?!(${allowed.join("|")})$).+`,
        message:
          "Import an area only through its public entry point: @/features/<area> (browser-safe) or @/features/<area>/server.",
      },
    ],
  },
];

const TESTS = ["src/**/*.test.{ts,tsx}"];

const boundaries = {
  name: "oakebase/boundaries",
  files: ["src/**/*.{ts,tsx}"],
  plugins: { oakebase },
  rules: {
    "import/no-restricted-paths": ["error", { zones: [...layerZones, ...featureZones] }],
    "import/no-cycle": ["error", { ignoreExternal: true }],
    "no-restricted-imports": entryPointOnly(["server"]),
    "react/no-danger": "error",
    "oakebase/no-server-actions": "error",
    "oakebase/disable-needs-reason": "error",
  },
};

/** Only the registry reads the areas' manifests. */
const registry = {
  name: "oakebase/registry",
  files: ["src/features/registry.ts"],
  rules: { "no-restricted-imports": entryPointOnly(["server", "manifest"]) },
};

/** fetch() lives in the data layer, the session plumbing and route handlers (rule D1). */
const noFetch = {
  name: "oakebase/no-fetch",
  files: ["src/**/*.{ts,tsx}"],
  ignores: ["src/data/**", "src/lib/session/**", "src/app/api/**", ...TESTS],
  rules: { "oakebase/no-fetch": "error" },
};

/** "use client" ⇔ *.client.tsx; pages and layouts never (rules C3, C10). */
const clientBoundary = {
  name: "oakebase/client-boundary",
  files: ["src/**/*.{ts,tsx}"],
  // shadcn writes its primitives with the directive.
  ignores: ["src/components/ui/**"],
  rules: { "oakebase/client-boundary": "error" },
};

/** Files that are server-only by their job (rule C5). */
const serverOnly = {
  name: "oakebase/server-only",
  files: [
    "src/features/*/server.ts",
    "src/features/*/*/loaders.ts",
    "src/lib/config/**/*.ts",
    "src/lib/session/**/*.ts",
    "src/data/session/**/*.ts",
    "src/data/api/server.ts",
  ],
  ignores: [...TESTS, "src/**/*.client.{ts,tsx}"],
  rules: { "oakebase/require-server-only": "error" },
};

/** Environment is read in lib/config only (rule F13). */
const env = {
  name: "oakebase/env",
  files: ["src/**/*.{ts,tsx}"],
  ignores: ["src/lib/config/**", ...TESTS],
  rules: { "oakebase/no-process-env": "error" },
};

/** Cookies and request headers are the session code's (rule F14). */
const cookies = {
  name: "oakebase/cookies",
  files: ["src/**/*.{ts,tsx}"],
  ignores: ["src/lib/session/**", "src/data/session/**"],
  rules: { "oakebase/no-cookie-access": "error" },
};

/** An area's index.ts stays browser-safe (rule B8). */
const browserSafeEntry = {
  name: "oakebase/browser-safe-entry",
  files: ["src/features/*/index.ts"],
  rules: { "oakebase/browser-safe-entry": "error" },
};

const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  boundaries,
  registry,
  noFetch,
  clientBoundary,
  serverOnly,
  env,
  cookies,
  browserSafeEntry,
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
    // Generated.
    "src/generated/**",
    // End-to-end run output (reports, traces, signed-in state).
    "e2e/.report/**",
    "e2e/.results/**",
    "e2e/.auth/**",
  ]),
]);

export default eslintConfig;

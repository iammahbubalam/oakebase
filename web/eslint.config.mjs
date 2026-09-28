import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";

// ---------------------------------------------------------------------------------------------
// Architecture boundaries (docs/web/architecture/folder-structure.md, rules B1–B3, C3, D1, F6).
// The `import/` plugin is the one eslint-config-next already registers (ADR-011) — no new
// dependency. A wrong import fails `pnpm lint`; `pnpm lint:fixtures` proves each rule still fires.
// ---------------------------------------------------------------------------------------------

const SRC = "./src";

/**
 * Which features a feature may import (public entry points only), mirroring the backend's module
 * map in CLAUDE.md. A feature may always import itself. Everything may use data, lib and domain.
 */
const FEATURE_DEPENDENCIES = {
  organization: [],
  identity: ["organization"],
  catalog: ["organization"],
  customer: ["organization"],
  supplier: ["organization"],
  inventory: ["catalog", "organization"],
  accounting: ["organization"],
  purchasing: ["inventory", "accounting", "catalog", "supplier", "organization"],
  sales: ["inventory", "accounting", "catalog", "customer", "organization"],
  audit: ["identity", "organization"],
};
const FEATURES = Object.keys(FEATURE_DEPENDENCIES);

/** Layers, top to bottom. A layer may import only layers below it (and itself). */
const layerZones = [
  // Nothing imports routes.
  { target: `${SRC}/!(app)/**/*`, from: `${SRC}/app`, message: "Nothing imports from app/ (routes only)." },
  // Features are imported by routes (and by other features through their public entry points).
  ...["components", "data", "lib", "domain"].map((layer) => ({
    target: `${SRC}/${layer}`,
    from: `${SRC}/features`,
    message: `${layer}/ sits below features/ and must not import them (folder-structure.md).`,
  })),
  // components/patterns → components/layout → components/ui
  {
    target: `${SRC}/components/layout`,
    from: `${SRC}/components/patterns`,
    message: "layout sits below patterns.",
  },
  {
    target: `${SRC}/components/ui`,
    from: `${SRC}/components/patterns`,
    message: "ui primitives know nothing of patterns.",
  },
  {
    target: `${SRC}/components/ui`,
    from: `${SRC}/components/layout`,
    message: "ui primitives know nothing of the shell.",
  },
  {
    target: `${SRC}/components/ui`,
    from: `${SRC}/data`,
    message: "ui primitives do not talk to the backend.",
  },
  // data → lib → domain
  ...["data", "lib", "domain"].map((layer) => ({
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

const boundaries = {
  name: "oakebase/boundaries",
  files: ["src/**/*.{ts,tsx}"],
  rules: {
    "import/no-restricted-paths": ["error", { zones: [...layerZones, ...featureZones] }],
    "import/no-cycle": ["error", { ignoreExternal: true }],
    "no-restricted-imports": [
      "error",
      {
        patterns: [
          {
            regex: "^@/features/[^/]+/(?!server$).+",
            message:
              "Import a feature only through its public entry point: @/features/<name> (client-safe) or @/features/<name>/server.",
          },
        ],
      },
    ],
    "no-restricted-syntax": [
      "error",
      {
        selector: "CallExpression[callee.name='fetch']",
        message: "No fetch() outside src/data and src/lib/session — use the typed API clients (rule D1).",
      },
    ],
    "react/no-danger": "error",
  },
};

/** The data layer, session plumbing and route handlers are where fetch() belongs. */
const fetchAllowed = {
  name: "oakebase/fetch-allowed",
  files: [
    "src/data/**/*.{ts,tsx}",
    "src/lib/session/**/*.{ts,tsx}",
    "src/app/api/**/*.{ts,tsx}",
    "src/**/*.test.{ts,tsx}",
  ],
  rules: { "no-restricted-syntax": "off" },
};

/** Pages and layouts are never Client Components (rule C3). */
const serverRoutes = {
  name: "oakebase/server-routes",
  files: ["src/app/**/page.tsx", "src/app/**/layout.tsx"],
  rules: {
    "no-restricted-syntax": [
      "error",
      {
        selector: "Program > ExpressionStatement[directive='use client']",
        message:
          "page.tsx and layout.tsx stay Server Components — put the interactive part in a *.client.tsx leaf (rule C3).",
      },
      {
        selector: "CallExpression[callee.name='fetch']",
        message: "No fetch() in routes — call a feature's server loader (rules B4, D1).",
      },
    ],
  },
};

const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  boundaries,
  fetchAllowed,
  serverRoutes,
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
    // Generated.
    "src/data/api/schema.d.ts",
  ]),
]);

export default eslintConfig;

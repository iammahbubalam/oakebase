#!/usr/bin/env node
// Proves the architecture lint rules in eslint.config.mjs still fire (tasks W-003, W-003b).
//
//   pnpm lint:fixtures
//
// Each case lints a small piece of code *as if* it lived at a given path in src/ and expects the
// named rule to report. A lint rule nobody tests can be switched off by a config change without
// anyone noticing — this is what keeps the `[lint]` tags in docs/web/architecture/rules.md honest.
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { ESLint } from "eslint";
import oakebase from "../eslint/oakebase-plugin.mjs";

const cases = [
  // --- Layer direction (B1) --------------------------------------------------------------------
  {
    name: "a ui primitive may not import the shell",
    path: "src/components/ui/__fixture__.tsx",
    code: `import { MENU_ICONS } from "@/components/shell/menu";\nexport const x = MENU_ICONS;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "lib may not import data (data → lib → domain)",
    path: "src/lib/__fixture__.ts",
    code: `import { ApiError } from "@/data/api/errors";\nexport const x = ApiError;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "domain stays pure",
    path: "src/domain/__fixture__.ts",
    code: `import { cn } from "@/lib/cn";\nexport const x = cn;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "components may not import features",
    path: "src/components/patterns/__fixture__.tsx",
    code: `import { LoginForm } from "@/features/identity";\nexport const x = LoginForm;\n`,
    rule: "import/no-restricted-paths",
  },
  // --- Areas (B2, B8) --------------------------------------------------------------------------
  {
    name: "an area is imported only through its public entry point",
    path: "src/app/(app)/__fixture__/page.tsx",
    code: `import { LoginForm } from "@/features/identity/session/components/login-form.client";\nexport default function P() { return <LoginForm />; }\n`,
    rule: "no-restricted-imports",
  },
  {
    name: "only the registry reads an area's manifest",
    path: "src/app/(app)/__fixture__/page.tsx",
    code: `import { manifest } from "@/features/sales/manifest";\nexport default function P() { return manifest.area; }\n`,
    rule: "no-restricted-imports",
  },
  {
    name: "control: the registry may read manifests",
    path: "src/features/registry.ts",
    code: `import { manifest } from "@/features/sales/manifest";\nexport const x = manifest;\n`,
    rule: null,
  },
  {
    name: "areas follow the backend's module direction (organization may not use identity)",
    path: "src/features/organization/__fixture__.ts",
    code: `import { LoginForm } from "@/features/identity";\nexport const x = LoginForm;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "sales may not use identity (not in the module map)",
    path: "src/features/sales/__fixture__.ts",
    code: `import { LoginForm } from "@/features/identity";\nexport const x = LoginForm;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "sales and purchasing never meet",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `import { manifest } from "../../purchasing/manifest";\nexport const x = manifest;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "an area's index.ts stays browser-safe (no loaders)",
    path: "src/features/sales/index.ts",
    code: `export { loadOrders } from "./orders/loaders";\n`,
    rule: "oakebase/browser-safe-entry",
  },
  {
    name: "control: an area may use data and components",
    path: "src/features/organization/__fixture__.ts",
    code: `import { ApiError } from "@/data/api/errors";\nimport { PageHeader } from "@/components/patterns/page-header";\nexport const x = [ApiError, PageHeader];\n`,
    rule: null,
  },
  // --- Server / client boundary (C3, C5, C10) --------------------------------------------------
  {
    name: "page.tsx is never a Client Component",
    path: "src/app/(app)/__fixture__/page.tsx",
    code: `"use client";\nexport default function P() { return null; }\n`,
    rule: "oakebase/client-boundary",
  },
  {
    name: "layout.tsx is never a Client Component",
    path: "src/app/(app)/__fixture__/layout.tsx",
    code: `"use client";\nexport default function L({ children }: { children: React.ReactNode }) { return children; }\n`,
    rule: "oakebase/client-boundary",
  },
  {
    name: '"use client" only in a *.client.tsx file',
    path: "src/features/sales/orders/components/__fixture__.tsx",
    code: `"use client";\nexport function X() { return null; }\n`,
    rule: "oakebase/client-boundary",
  },
  {
    name: 'a *.client.tsx file carries "use client"',
    path: "src/features/sales/orders/components/__fixture__.client.tsx",
    code: `export function X() { return null; }\n`,
    rule: "oakebase/client-boundary",
  },
  {
    name: "control: a *.client.tsx file with its directive",
    path: "src/features/sales/orders/components/__fixture__.client.tsx",
    code: `"use client"; // fixture\nexport function X() { return null; }\n`,
    rule: null,
  },
  {
    name: "control: error.tsx is a client boundary by Next's rule",
    path: "src/app/(app)/__fixture__/error.tsx",
    code: `"use client"; // Next requires error boundaries to be client components\nexport default function E() { return null; }\n`,
    rule: null,
  },
  {
    name: 'error.tsx carries "use client" (Next requires it)',
    path: "src/app/(app)/__fixture__/error.tsx",
    code: `export default function E() { return null; }\n`,
    rule: "oakebase/client-boundary",
  },
  {
    name: "an object's loaders.ts is server-only",
    path: "src/features/sales/orders/loaders.ts",
    code: `export async function loadOrders() { return []; }\n`,
    rule: "oakebase/require-server-only",
  },
  {
    name: "an area's server.ts is server-only",
    path: "src/features/sales/server.ts",
    code: `export const x = 1;\n`,
    rule: "oakebase/require-server-only",
  },
  {
    name: "lib/config is server-only",
    path: "src/lib/config/__fixture__.ts",
    code: `export const x = 1;\n`,
    rule: "oakebase/require-server-only",
  },
  // --- Data, writes, security (D1, E7, F6, F13, F14) -------------------------------------------
  {
    name: "no fetch() in components",
    path: "src/components/patterns/__fixture__.tsx",
    code: `export async function load() { return fetch("/api/backend/api/v1/me"); }\n`,
    rule: "oakebase/no-fetch",
  },
  {
    name: "no window.fetch() in features",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `export async function load() { return window.fetch("/api/backend/api/v1/me"); }\n`,
    rule: "oakebase/no-fetch",
  },
  {
    name: "no fetch() in routes",
    path: "src/app/(app)/__fixture__/page.tsx",
    code: `export default async function P() { await fetch("http://localhost:8080/api/v1/me"); return null; }\n`,
    rule: "oakebase/no-fetch",
  },
  {
    name: "no Server Actions (file level)",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `"use server";\nexport async function save() {}\n`,
    rule: "oakebase/no-server-actions",
  },
  {
    name: "no Server Actions (inline)",
    path: "src/features/sales/orders/components/__fixture__.tsx",
    code: `export function F() { async function save() { "use server"; } return <form action={save} />; }\n`,
    rule: "oakebase/no-server-actions",
  },
  {
    name: "process.env only in lib/config",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `export const url = process.env.OAKEBASE_API_URL;\n`,
    rule: "oakebase/no-process-env",
  },
  {
    name: "control: process.env.NODE_ENV is not a setting",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `export const dev = process.env.NODE_ENV !== "production";\n`,
    rule: null,
  },
  {
    name: "next/headers only in the session code",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `import { cookies } from "next/headers";\nexport const x = cookies;\n`,
    rule: "oakebase/no-cookie-access",
  },
  {
    name: "the browser never reads document.cookie",
    path: "src/components/shell/__fixture__.client.tsx",
    code: `"use client"; // fixture\nexport const x = () => document.cookie;\n`,
    rule: "oakebase/no-cookie-access",
  },
  {
    name: "a disabled lint rule says why",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `// eslint-disable-next-line no-console\nexport const x = 1;\n`,
    rule: "oakebase/disable-needs-reason",
  },
  {
    name: "control: a disabled lint rule with its reason",
    path: "src/features/sales/orders/__fixture__.ts",
    code: `// eslint-disable-next-line no-console -- fixture\nexport const x = 1;\n`,
    rule: null,
  },
  {
    name: "no dangerouslySetInnerHTML",
    path: "src/components/patterns/__fixture__.tsx",
    code: `export function X({ html }: { html: string }) { return <div dangerouslySetInnerHTML={{ __html: html }} />; }\n`,
    rule: "react/no-danger",
  },
];

const BOUNDARY_RULES = new Set([
  "import/no-restricted-paths",
  "no-restricted-imports",
  "react/no-danger",
  "import/no-cycle",
  ...Object.keys(oakebase.rules).map((rule) => `oakebase/${rule}`),
]);

let failed = 0;

// A rule without a firing case could be switched off unnoticed.
for (const rule of BOUNDARY_RULES) {
  if (rule !== "import/no-cycle" && !cases.some((c) => c.rule === rule)) {
    console.log(`✗ ${rule} has no fixture case`);
    failed++;
  }
}
function report(name, expected, messages) {
  const fired = new Set(messages.map((m) => m.ruleId).filter((id) => BOUNDARY_RULES.has(id)));
  const ok = expected ? fired.has(expected) : fired.size === 0;
  if (!ok) failed++;
  console.log(
    `${ok ? "✓" : "✗"} ${name}${ok ? "" : ` — expected ${expected ?? "no boundary error"}, got [${[...fired].join(", ")}]`}`,
  );
}

// Virtual files: import/no-cycle needs real files on disk, so it is off for these cases only.
const virtual = new ESLint({ overrideConfig: { rules: { "import/no-cycle": "off" } } });
for (const c of cases) {
  const [result] = await virtual.lintText(c.code, { filePath: c.path });
  report(c.name, c.rule, result.messages);
}

// import/no-cycle, on two real files written for the check and removed after.
const dir = "src/domain/__cycle_fixture__";
try {
  mkdirSync(dir, { recursive: true });
  writeFileSync(`${dir}/a.ts`, `import { b } from "./b";\nexport const a = () => b;\n`);
  writeFileSync(`${dir}/b.ts`, `import { a } from "./a";\nexport const b = () => a;\n`);
  const [result] = await new ESLint().lintFiles([`${dir}/a.ts`]);
  report("no import cycles", "import/no-cycle", result.messages);
} finally {
  rmSync(dir, { recursive: true, force: true });
}

if (failed) {
  console.error(`\n${failed} lint fixture(s) failed.`);
  process.exit(1);
}
console.log(`\nAll ${cases.length + 1} lint fixtures behave as expected.`);

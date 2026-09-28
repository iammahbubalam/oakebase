#!/usr/bin/env node
// Proves the architecture lint rules in eslint.config.mjs still fire (task W-003).
//
//   pnpm lint:fixtures
//
// Each case lints a small piece of code *as if* it lived at a given path in src/ and expects the
// named rule to report. A lint rule nobody tests can be switched off by a config change without
// anyone noticing — this is what keeps the `[lint]` tags in docs/web/architecture/rules.md honest.
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { ESLint } from "eslint";

const cases = [
  {
    name: "a ui primitive may not import the shell",
    path: "src/components/ui/__fixture__.tsx",
    code: `import { NAV } from "@/components/layout/nav";\nexport const x = NAV;\n`,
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
  {
    name: "a feature is imported only through its public entry point",
    path: "src/app/(app)/__fixture__/page.tsx",
    code: `import { LoginForm } from "@/features/identity/components/login-form.client";\nexport default function P() { return <LoginForm />; }\n`,
    rule: "no-restricted-imports",
  },
  {
    name: "features follow the backend's module direction (organization may not use identity)",
    path: "src/features/organization/__fixture__.ts",
    code: `import { LoginForm } from "@/features/identity";\nexport const x = LoginForm;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "no fetch() in components",
    path: "src/components/patterns/__fixture__.tsx",
    code: `export async function load() { return fetch("/api/backend/api/v1/me"); }\n`,
    rule: "no-restricted-syntax",
  },
  {
    name: "page.tsx is never a Client Component",
    path: "src/app/(app)/__fixture__/page.tsx",
    code: `"use client";\nexport default function P() { return null; }\n`,
    rule: "no-restricted-syntax",
  },
  {
    name: "no dangerouslySetInnerHTML",
    path: "src/components/patterns/__fixture__.tsx",
    code: `export function X({ html }: { html: string }) { return <div dangerouslySetInnerHTML={{ __html: html }} />; }\n`,
    rule: "react/no-danger",
  },
  {
    name: "sales may not use identity (not in the module map)",
    path: "src/features/sales/__fixture__.ts",
    code: `import { LoginForm } from "@/features/identity";\nexport const x = LoginForm;\n`,
    rule: "import/no-restricted-paths",
  },
  {
    name: "control: a feature may use data and components",
    path: "src/features/organization/__fixture__.ts",
    code: `import { ApiError } from "@/data/api/errors";\nimport { PageHeader } from "@/components/patterns/page-header";\nexport const x = [ApiError, PageHeader];\n`,
    rule: null,
  },
];

const BOUNDARY_RULES = new Set([
  "import/no-restricted-paths",
  "no-restricted-imports",
  "no-restricted-syntax",
  "react/no-danger",
  "import/no-cycle",
]);

let failed = 0;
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

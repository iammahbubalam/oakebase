// Oakebase's own lint rules (docs/web/architecture/rules.md). A local file, not a package: no new
// dependency (ADR-011). Each rule checks one thing; *where* it applies is decided in
// eslint.config.mjs with `files`/`ignores`, so no rule needs path logic except the two that are
// about file names. Every rule has a case in scripts/lint-fixtures.mjs proving it fires.

const directives = (program) =>
  program.body
    .filter((node) => node.type === "ExpressionStatement" && typeof node.directive === "string")
    .map((node) => ({ node, value: node.directive }));

const isClientFile = (filename) => /\.client\.tsx?$/.test(filename);
const isErrorBoundary = (filename) => /[/\\]app[/\\](.*[/\\])?(global-)?error\.tsx?$/.test(filename);
const isRouteFile = (filename) => /[/\\]app[/\\].*[/\\](page|layout|template|default)\.tsx?$/.test(filename);

/** `fetch()` belongs to the data layer and the session plumbing (rule D1). */
const noFetch = {
  meta: {
    type: "problem",
    messages: {
      fetch: "No fetch() here — use the typed API clients in src/data (rule D1).",
    },
    schema: [],
  },
  create(context) {
    const isFetch = (callee) =>
      (callee.type === "Identifier" && callee.name === "fetch") ||
      (callee.type === "MemberExpression" &&
        !callee.computed &&
        callee.property.name === "fetch" &&
        callee.object.type === "Identifier" &&
        ["window", "globalThis", "self"].includes(callee.object.name));
    return {
      CallExpression(node) {
        if (isFetch(node.callee)) context.report({ node, messageId: "fetch" });
      },
    };
  },
};

/**
 * `"use client"` marks a browser boundary, and the file name says so: the directive only in
 * `*.client.ts(x)`, and every `*.client.ts(x)` starts with it (rule C10). Pages and layouts are
 * never browser components (rule C3); error.tsx always is (Next's rule). Hooks need no directive — only components that are used
 * from the server side do.
 */
const clientBoundary = {
  meta: {
    type: "problem",
    messages: {
      route:
        "page.tsx and layout.tsx stay Server Components — put the interactive part in a *.client.tsx leaf (rule C3).",
      name: '"use client" only in files named *.client.tsx — rename the file (rule C10).',
      missing: 'A *.client.tsx file must start with "use client" (rule C10).',
      boundary:
        'error.tsx must start with "use client" — Next requires error boundaries to be Client Components.',
    },
    schema: [],
  },
  create(context) {
    const filename = context.filename;
    return {
      Program(program) {
        const useClient = directives(program).find((d) => d.value === "use client");
        if (isErrorBoundary(filename)) {
          if (!useClient) context.report({ node: program, messageId: "boundary" });
        } else if (useClient && isRouteFile(filename))
          context.report({ node: useClient.node, messageId: "route" });
        else if (useClient && !isClientFile(filename))
          context.report({ node: useClient.node, messageId: "name" });
        else if (!useClient && isClientFile(filename))
          context.report({ node: program, messageId: "missing" });
      },
    };
  },
};

/** Files that hold server-only code must say so, so a browser import fails the build (rule C5). */
const requireServerOnly = {
  meta: {
    type: "problem",
    messages: {
      missing: 'This file is server-only: add `import "server-only";` as its first import (rule C5).',
    },
    schema: [],
  },
  create(context) {
    return {
      Program(program) {
        const has = program.body.some(
          (node) => node.type === "ImportDeclaration" && node.source.value === "server-only",
        );
        if (!has) context.report({ node: program, messageId: "missing" });
      },
    };
  },
};

/** Environment variables are read in lib/config only (rule F13). `NODE_ENV` is not a setting. */
const noProcessEnv = {
  meta: {
    type: "problem",
    messages: {
      env: "Read environment variables in src/lib/config only, and import the typed value (rule F13).",
    },
    schema: [],
  },
  create(context) {
    return {
      MemberExpression(node) {
        const isEnv =
          node.object.type === "Identifier" &&
          node.object.name === "process" &&
          !node.computed &&
          node.property.name === "env";
        if (!isEnv) return;
        const parent = node.parent;
        const nodeEnv =
          parent?.type === "MemberExpression" &&
          parent.object === node &&
          !parent.computed &&
          parent.property.name === "NODE_ENV";
        if (!nodeEnv) context.report({ node, messageId: "env" });
      },
    };
  },
};

/** Cookies and request headers are the session code's business (rule F14). */
const noCookieAccess = {
  meta: {
    type: "problem",
    messages: {
      headers: "next/headers (cookies, headers) belongs to src/lib/session and src/data/session (rule F14).",
      document: "The browser never touches cookies — the session cookies are httpOnly (rule F14).",
    },
    schema: [],
  },
  create(context) {
    return {
      ImportDeclaration(node) {
        if (node.source.value === "next/headers") context.report({ node, messageId: "headers" });
      },
      MemberExpression(node) {
        if (
          node.object.type === "Identifier" &&
          node.object.name === "document" &&
          !node.computed &&
          node.property.name === "cookie"
        )
          context.report({ node, messageId: "document" });
      },
    };
  },
};

/** One way to write: the BFF proxy (ADR-008). No Server Actions, file-level or inline. */
const noServerActions = {
  meta: {
    type: "problem",
    messages: {
      action:
        'No "use server" — writes go through the API proxy with the mutation helpers (rule E7, ADR-008).',
    },
    schema: [],
  },
  create(context) {
    const check = (body) => {
      for (const d of directives({ body })) {
        if (d.value === "use server") context.report({ node: d.node, messageId: "action" });
      }
    };
    return {
      Program: (program) => check(program.body),
      "FunctionDeclaration > BlockStatement, FunctionExpression > BlockStatement, ArrowFunctionExpression > BlockStatement":
        (block) => check(block.body),
    };
  },
};

/**
 * An area's index.ts is its browser-safe entry point: it may not pull in server-only code
 * (loaders, server.ts, `server-only`), or every client importer breaks at build time (rule B8).
 */
const browserSafeEntry = {
  meta: {
    type: "problem",
    messages: {
      server:
        "index.ts is browser-safe: export server code (loaders, server-only modules) from server.ts instead (rule B8).",
    },
    schema: [],
  },
  create(context) {
    const serverish = (source) =>
      typeof source === "string" &&
      (source === "server-only" || /(^|\/)(loaders|server)(\.ts)?$/.test(source));
    const check = (node) => {
      if (node.source && serverish(node.source.value)) context.report({ node, messageId: "server" });
    };
    return { ImportDeclaration: check, ExportNamedDeclaration: check, ExportAllDeclaration: check };
  },
};

/**
 * Every `eslint-disable…` comment says why, after ` -- ` (rule J3): a disabled rule without a reason
 * is a silent hole in the guard rails.
 */
const disableNeedsReason = {
  meta: {
    type: "problem",
    messages: { reason: 'Say why the rule is off: "eslint-disable-next-line <rule> -- <reason>" (rule J3).' },
    schema: [],
  },
  create(context) {
    return {
      Program() {
        for (const comment of context.sourceCode.getAllComments()) {
          const text = comment.value.trim();
          if (/^eslint-disable(-next-line|-line)?\b/.test(text) && !/\s--\s*\S/.test(text)) {
            context.report({ loc: comment.loc, messageId: "reason" });
          }
        }
      },
    };
  },
};

const plugin = {
  meta: { name: "oakebase" },
  rules: {
    "no-fetch": noFetch,
    "client-boundary": clientBoundary,
    "require-server-only": requireServerOnly,
    "no-process-env": noProcessEnv,
    "no-cookie-access": noCookieAccess,
    "no-server-actions": noServerActions,
    "browser-safe-entry": browserSafeEntry,
    "disable-needs-reason": disableNeedsReason,
  },
};

export default plugin;

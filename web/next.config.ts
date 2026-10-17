import type { NextConfig } from "next";

/**
 * Baseline security headers on every response (docs/web/architecture/security.md). The Content
 * Security Policy comes separately, with nonces, in W-079.
 */
const securityHeaders = [
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "X-Frame-Options", value: "DENY" },
  // Location is allowed for this site only (and the browser still asks the person): a field rep saves a customer's place with
  // "Use my current location". Every other powerful feature stays off, and no embedded page may use any of them.
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=(self), payment=(), usb=()" },
];

const nextConfig: NextConfig = {
  // ADR-006: the compiler memoizes; hand-written useMemo/useCallback need a measured reason (rule I2).
  reactCompiler: true,
  // Links and router.push() are type-checked against the real routes.
  typedRoutes: true,
  poweredByHeader: false,
  // The container image runs the self-contained server (`.next/standalone`); a normal build and `next start` are unchanged.
  output: process.env.OAKEBASE_STANDALONE === "1" ? "standalone" : undefined,
  allowedDevOrigins: ["192.168.0.213"],

  async headers() {
    return [{ source: "/:path*", headers: securityHeaders }];
  },
};

export default nextConfig;

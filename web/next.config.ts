import type { NextConfig } from "next";

/**
 * Baseline security headers on every response (docs/web/architecture/security.md). The Content
 * Security Policy comes separately, with nonces, in W-079.
 */
const securityHeaders = [
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=(), payment=(), usb=()" },
];

const nextConfig: NextConfig = {
  // ADR-006: the compiler memoizes; hand-written useMemo/useCallback need a measured reason (rule I2).
  reactCompiler: true,
  // Links and router.push() are type-checked against the real routes.
  typedRoutes: true,
  poweredByHeader: false,
  allowedDevOrigins: ["192.168.0.213"],

  async headers() {
    return [{ source: "/:path*", headers: securityHeaders }];
  },
};

export default nextConfig;

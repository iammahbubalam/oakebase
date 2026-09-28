import "server-only";

/** Base URL of the Spring API, server-side only — the browser never talks to it directly. */
export function apiBaseUrl(): string {
  const url = process.env.OAKEBASE_API_URL;
  if (!url) {
    throw new Error("OAKEBASE_API_URL is not set — see web/.env.example");
  }
  return url.replace(/\/+$/, "");
}

export const isProduction = process.env.NODE_ENV === "production";

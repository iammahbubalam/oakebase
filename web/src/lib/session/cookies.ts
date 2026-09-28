import "server-only";
import type { NextResponse } from "next/server";
import { isProduction } from "@/lib/config/server-env";

/**
 * Cookie names. All httpOnly: no script on the page can read a token. The access token is
 * short-lived (the backend issues 15 minutes); the refresh token lives as long as the backend's
 * session (30 days) and is rotated on every refresh.
 */
export const ACCESS_COOKIE = "oke_at";
export const REFRESH_COOKIE = "oke_rt";
export const DEVICE_COOKIE = "oke_dev";

const ACCESS_MAX_AGE = 14 * 60; // a minute under the backend's 15, so we refresh before it expires
const REFRESH_MAX_AGE = 30 * 24 * 60 * 60;
const DEVICE_MAX_AGE = 5 * 365 * 24 * 60 * 60;

const base = {
  httpOnly: true,
  secure: isProduction,
  sameSite: "lax" as const,
  path: "/",
};

export type Tokens = { accessToken: string; refreshToken: string };

export function setSessionCookies(response: NextResponse, tokens: Tokens) {
  response.cookies.set(ACCESS_COOKIE, tokens.accessToken, { ...base, maxAge: ACCESS_MAX_AGE });
  response.cookies.set(REFRESH_COOKIE, tokens.refreshToken, { ...base, maxAge: REFRESH_MAX_AGE });
}

export function clearSessionCookies(response: NextResponse) {
  response.cookies.set(ACCESS_COOKIE, "", { ...base, maxAge: 0 });
  response.cookies.set(REFRESH_COOKIE, "", { ...base, maxAge: 0 });
}

/** A stable id per browser. The backend binds a refresh token to it (`X-Device-Id`). */
export function setDeviceCookie(response: NextResponse, deviceId: string) {
  response.cookies.set(DEVICE_COOKIE, deviceId, { ...base, maxAge: DEVICE_MAX_AGE });
}

import { NextResponse, type NextRequest } from "next/server";
import { z } from "zod";
import { DEVICE_COOKIE, setDeviceCookie, setSessionCookies } from "@/lib/session/cookies";
import { login } from "@/lib/session/backend-auth";
import { clientContext } from "@/lib/session/client-address";
import { isSameOrigin } from "@/lib/session/origin";

const Body = z.object({
  username: z.string().min(1).max(50),
  password: z.string().min(1).max(200),
});

export async function POST(request: NextRequest) {
  if (!isSameOrigin(request)) {
    return NextResponse.json(
      { code: "WEB.CROSS_ORIGIN", message: "Cross-origin request refused" },
      { status: 403 },
    );
  }
  const parsed = Body.safeParse(await request.json().catch(() => null));
  if (!parsed.success) {
    return NextResponse.json(
      { code: "COMMON.VALIDATION_FAILED", message: "Username and password are required" },
      { status: 400 },
    );
  }

  const deviceId = request.cookies.get(DEVICE_COOKIE)?.value ?? crypto.randomUUID();
  const result = await login(
    parsed.data.username,
    parsed.data.password,
    deviceId,
    clientContext(request.headers),
  );

  if (!result.ok) {
    return NextResponse.json(result.body ?? { code: "COMMON.UNEXPECTED" }, {
      status: result.status,
      headers: result.retryAfter ? { "Retry-After": result.retryAfter } : undefined,
    });
  }

  const response = NextResponse.json({ displayName: result.displayName });
  setDeviceCookie(response, deviceId);
  setSessionCookies(response, result.tokens);
  return response;
}

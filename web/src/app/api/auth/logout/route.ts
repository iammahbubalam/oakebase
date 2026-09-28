import { NextResponse, type NextRequest } from "next/server";
import { REFRESH_COOKIE, clearSessionCookies } from "@/lib/session/cookies";
import { logout } from "@/lib/session/backend-auth";
import { clientContext } from "@/lib/session/client-address";
import { isSameOrigin } from "@/lib/session/origin";

export async function POST(request: NextRequest) {
  if (!isSameOrigin(request)) {
    return NextResponse.json(
      { code: "WEB.CROSS_ORIGIN", message: "Cross-origin request refused" },
      { status: 403 },
    );
  }
  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;
  if (refreshToken) {
    await logout(refreshToken, clientContext(request.headers)); // revokes the session server-side; failures still clear cookies
  }
  const response = new NextResponse(null, { status: 204 });
  clearSessionCookies(response);
  return response;
}

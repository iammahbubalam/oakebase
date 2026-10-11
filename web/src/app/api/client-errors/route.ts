import { NextResponse, type NextRequest } from "next/server";
import packageJson from "../../../../package.json";
import { sanitizeReport } from "@/lib/errors/client-report";
import { isSameOrigin } from "@/lib/session/origin";

/** Reports are tiny; anything bigger is not one. */
const MAX_BYTES = 2048;

/**
 * Unexpected client errors, written as one structured line to the server log (ADR-017, W-080) so they can be joined
 * with the backend's log by correlation id. Same-origin only, size-limited, allow-listed fields only: no message, no
 * stack, no token, no personal data. Works without a session (an error on the sign-in page is still an error).
 */
export async function POST(request: NextRequest) {
  if (!isSameOrigin(request)) {
    return NextResponse.json(
      { code: "WEB.CROSS_ORIGIN", message: "Cross-origin request refused" },
      { status: 403 },
    );
  }
  const text = await request.text();
  if (text.length > MAX_BYTES) return new NextResponse(null, { status: 413 });

  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    return new NextResponse(null, { status: 400 });
  }
  const report = sanitizeReport(parsed);
  if (!report) return new NextResponse(null, { status: 400 });

  console.error(JSON.stringify({ event: "client_error", appVersion: packageJson.version, ...report }));
  return new NextResponse(null, { status: 204 });
}

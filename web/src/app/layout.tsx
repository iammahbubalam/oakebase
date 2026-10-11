import type { Metadata } from "next";
import "./globals.css";

/**
 * Every page is rendered per request. The Content-Security-Policy (W-079) carries a fresh nonce that Next puts on
 * its scripts while rendering; a page prerendered at build time has no nonce, and the browser would refuse its scripts.
 * Our pages need a signed-in user anyway, so nothing of value is prerendered.
 */
export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: { default: "Oakebase", template: "%s · Oakebase" },
  description: "Oakebase ERP",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className="h-full antialiased">
      <body className="min-h-full flex flex-col">{children}</body>
    </html>
  );
}

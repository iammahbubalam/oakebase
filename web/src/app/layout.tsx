import type { Metadata } from "next";
import "./globals.css";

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

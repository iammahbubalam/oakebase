import type { Metadata } from "next";
import "./globals.css";
import { Toaster } from "@/components/shell/toaster.client";

export const metadata: Metadata = {
  title: { default: "Oakebase", template: "%s · Oakebase" },
  description: "Oakebase ERP",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className="h-full antialiased">
      <body className="min-h-full flex flex-col">
        {children}
        <Toaster />
      </body>
    </html>
  );
}

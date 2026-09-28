"use client"; // the toast host renders in the browser

import { Toaster as Host } from "@/components/ui/sonner";

export function Toaster() {
  return <Host richColors closeButton />;
}

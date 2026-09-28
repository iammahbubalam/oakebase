"use client"; // the browser's query cache lives in React context

import { QueryClientProvider } from "@tanstack/react-query";
import { getQueryClient } from "@/data/query/client";

/** Wraps the signed-in pages only; /login has no cached data to hold. */
export function QueryProvider({ children }: { children: React.ReactNode }) {
  return <QueryClientProvider client={getQueryClient()}>{children}</QueryClientProvider>;
}

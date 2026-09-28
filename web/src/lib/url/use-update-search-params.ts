import type { Route } from "next";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { toSearchString } from "./search-params";

/**
 * Changes some URL parameters and keeps the rest. It **replaces** the history entry — typing a
 * filter must not fill the Back button with every keystroke — and keeps the scroll position.
 * The page re-renders on the server with the new parameters (rule D4).
 */
export function useUpdateSearchParams() {
  const router = useRouter();
  const pathname = usePathname();
  const current = useSearchParams();

  return (patch: Record<string, string | number | boolean | null | undefined>) => {
    const next: Record<string, string | number | boolean | null | undefined> = Object.fromEntries(
      current.entries(),
    );
    Object.assign(next, patch);
    // The same page with other parameters: the path came from the router itself.
    router.replace(`${pathname}${toSearchString(next)}` as Route, { scroll: false });
  };
}

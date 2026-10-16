"use client"; // listens to the tab becoming visible again

import { useRouter } from "next/navigation";
import { useEffect } from "react";

/** How long the tab must have been hidden before coming back redraws the page. */
export const HIDDEN_FOR_MS = 60_000;

/**
 * Redraws the server-rendered page when the tab comes back after a while away, so what a person may do is what is true now:
 * a role revoked while the tab sat open stops being offered on the next glance, not on the next click (guide §3.2, §7.4).
 * Renders nothing. A short switch to another tab does not refresh (a half-filled form would flicker for nothing).
 */
export function RefreshOnFocus() {
  const router = useRouter();
  useEffect(() => {
    let hiddenAt: number | null = null;
    const onChange = () => {
      if (document.visibilityState === "hidden") {
        hiddenAt = Date.now();
        return;
      }
      if (hiddenAt !== null && Date.now() - hiddenAt >= HIDDEN_FOR_MS) router.refresh();
      hiddenAt = null;
    };
    document.addEventListener("visibilitychange", onChange);
    return () => document.removeEventListener("visibilitychange", onChange);
  }, [router]);
  return null;
}

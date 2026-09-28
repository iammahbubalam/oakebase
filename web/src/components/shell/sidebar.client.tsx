"use client"; // highlights the current page, which only the browser's path knows

import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/cn";
import { orgPath } from "@/lib/url/org-path";
import { MENU_ICONS, type MenuEntry } from "./menu";

/** The main menu. `entries` arrive already filtered for this user and organization, on the server. */
export function Sidebar({
  entries,
  orgSlug,
  onNavigate,
}: {
  entries: MenuEntry[];
  orgSlug: string;
  /** Called when a link is followed — the small-screen menu closes itself with it. */
  onNavigate?: () => void;
}) {
  const pathname = usePathname();
  const home = orgPath(orgSlug);
  // The most specific entry wins: on /demo/catalog/products only "Products" is current, not also
  // "Catalog setup" (/demo/catalog).
  const current = entries
    .map((item) => orgPath(orgSlug, item.href))
    .filter((href) =>
      href === home ? pathname === home : pathname === href || pathname.startsWith(`${href}/`),
    )
    .sort((a, b) => b.length - a.length)[0];

  return (
    <nav aria-label="Main" className="flex flex-col gap-0.5 p-2">
      {entries.map((item) => {
        const href = orgPath(orgSlug, item.href);
        const active = href === current;
        const Icon = MENU_ICONS[item.icon];
        return (
          <Link
            key={item.href}
            href={href}
            aria-current={active ? "page" : undefined}
            onClick={onNavigate}
            className={cn(
              "flex items-center gap-2 rounded-md px-3 py-2 text-sm text-muted-foreground hover:bg-muted hover:text-foreground",
              active && "bg-muted font-medium text-foreground",
            )}
          >
            <Icon className="size-4" aria-hidden />
            <span className="flex-1">{item.label}</span>
            {!item.ready && <span className="text-[10px] uppercase tracking-wide opacity-60">soon</span>}
          </Link>
        );
      })}
    </nav>
  );
}

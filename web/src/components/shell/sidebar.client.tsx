"use client"; // reads the current path for the active link and the client-side session context (server-rendered in W-023)

import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/cn";
import { useWorkspace } from "@/data/session/workspace-provider.client";
import { MENU_ICONS, type MenuEntry } from "./menu";

/** Renders the menu entries the areas declared (`features/registry.ts`), filtered by permission. */
export function Sidebar({ entries }: { entries: MenuEntry[] }) {
  const pathname = usePathname();
  const { can } = useWorkspace();
  const items = entries.filter((item) => !item.permission || can(item.permission));

  return (
    <nav aria-label="Main" className="flex flex-col gap-0.5 p-2">
      {items.map((item) => {
        const active = item.href === "/" ? pathname === "/" : pathname.startsWith(item.href);
        const Icon = MENU_ICONS[item.icon];
        return (
          <Link
            key={item.href}
            href={item.href}
            aria-current={active ? "page" : undefined}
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

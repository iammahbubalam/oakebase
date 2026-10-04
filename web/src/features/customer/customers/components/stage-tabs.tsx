import type { Route } from "next";
import Link from "next/link";
import { cn } from "@/lib/cn";
import { toSearchString } from "@/lib/url/search-params";
import { CUSTOMER_STAGE, type CustomerStage } from "../stage";

/**
 * Filter by pipeline stage. Plain links that change `?stage=` (keeping the search): server-rendered,
 * no JavaScript, and Back/refresh keep the filter (rule D4).
 */
export function StageTabs({
  basePath,
  current,
  q,
}: {
  basePath: string;
  current?: CustomerStage;
  q?: string;
}) {
  const tabs: { stage?: CustomerStage; label: string }[] = [
    { label: "All" },
    ...(Object.keys(CUSTOMER_STAGE) as CustomerStage[]).map((stage) => ({
      stage,
      label: CUSTOMER_STAGE[stage].label,
    })),
  ];
  return (
    <nav aria-label="Filter by stage" className="flex flex-wrap gap-1">
      {tabs.map((tab) => {
        const active = tab.stage === current;
        return (
          <Link
            key={tab.label}
            href={`${basePath}${toSearchString({ q, stage: tab.stage })}` as Route}
            aria-current={active ? "page" : undefined}
            className={cn(
              "rounded-md px-2.5 py-1 text-sm text-muted-foreground hover:bg-muted hover:text-foreground",
              active && "bg-muted font-medium text-foreground",
            )}
          >
            {tab.label}
          </Link>
        );
      })}
    </nav>
  );
}

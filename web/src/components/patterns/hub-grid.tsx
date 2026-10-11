import type { LucideIcon } from "lucide-react";
import Link from "next/link";
import { NoPermission } from "@/components/patterns/no-permission";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { orgPath } from "@/lib/url/org-path";

export type HubCard = { href: string; title: string; description: string; icon?: LucideIcon };

/**
 * The cards of an area's hub page (Sales, Purchasing, Inventory, …): each opens one of the area's screens. The page
 * passes only the cards the user may open, so an empty list means they may open none — it then says so instead of
 * showing a heading over nothing.
 */
export function HubGrid({
  orgSlug,
  cards,
  what,
}: {
  orgSlug: string;
  cards: readonly HubCard[];
  what: string;
}) {
  if (cards.length === 0) return <NoPermission what={what} />;
  return (
    <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
      {cards.map((card) => {
        const Icon = card.icon;
        return (
          <Link key={card.href} href={orgPath(orgSlug, card.href)} className="group block">
            <Card className="h-full transition-shadow hover:shadow-md">
              <CardHeader>
                <div className="flex items-center gap-3">
                  {Icon && (
                    <div className="rounded-md border p-2 text-muted-foreground group-hover:text-primary">
                      <Icon className="size-5" aria-hidden />
                    </div>
                  )}
                  <CardTitle className="group-hover:text-primary group-hover:underline">
                    {card.title}
                  </CardTitle>
                </div>
              </CardHeader>
              <CardContent>
                <p className="text-xs text-muted-foreground">{card.description}</p>
              </CardContent>
            </Card>
          </Link>
        );
      })}
    </div>
  );
}

import Link from "next/link";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { formatCalendarDate } from "@/domain/datetime";
import { orgPath } from "@/lib/url/org-path";

export type DemandGlance = { date: string; products: number; places: number; shortProducts: number };

/** Tomorrow at a glance for the person who plans the day: how much is wanted and whether anything is short, one tap from the full view. */
export function DemandCard({ orgSlug, glance }: { orgSlug: string; glance: DemandGlance }) {
  const { products, places, shortProducts } = glance;
  const href = orgPath(orgSlug, `/sales/demand?date=${glance.date}`);
  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Tomorrow&apos;s demand</CardTitle>
        <CardDescription>
          What is wanted on {formatCalendarDate(glance.date)}, against the shelf.
        </CardDescription>
      </CardHeader>
      <CardContent className="text-sm">
        {products === 0 ? (
          <p className="text-muted-foreground">Nothing is wanted for tomorrow at the places you can see.</p>
        ) : (
          <p>
            {products === 1 ? "1 product" : `${products} products`} across{" "}
            {places === 1 ? "1 place" : `${places} places`}
            {" · "}
            {shortProducts === 0 ? (
              <span className="text-muted-foreground">nothing short</span>
            ) : (
              <strong className="text-destructive">
                {shortProducts === 1 ? "1 product short" : `${shortProducts} products short`}
              </strong>
            )}
          </p>
        )}
        <Link href={href} className="mt-2 inline-block underline">
          Open the demand
        </Link>
      </CardContent>
    </Card>
  );
}

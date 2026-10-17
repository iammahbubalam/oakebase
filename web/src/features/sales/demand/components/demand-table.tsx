import { AlertTriangleIcon } from "lucide-react";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatQuantity } from "@/domain/quantity";
import { cn } from "@/lib/cn";
import { groupByPlace, isShort, type Demand, type DemandRow, type DemandTotal } from "../mappers";

/** "Short 120 L" with a symbol: a shortfall is never shown by colour alone. */
function Shortfall({ figure }: { figure: DemandRow | DemandTotal }) {
  if (!isShort(figure)) return <span className="text-muted-foreground">—</span>;
  return (
    <span className="inline-flex items-center gap-1 font-medium text-destructive">
      <AlertTriangleIcon className="size-3.5" aria-hidden />
      Short {formatQuantity(figure.shortfall, figure.baseUom.code)}
    </span>
  );
}

const quantity = (figure: { baseUom: { code: string } }, value: string) =>
  formatQuantity(value, figure.baseUom.code);

/**
 * The day's demand: first what each product needs in all, then place by place with what is on the shelf. A shortfall is per
 * place and never netted across places (a surplus in one place does not cover a shortage in another — that is a transfer).
 */
export function DemandTable({ demand }: { demand: Pick<Demand, "rows" | "totals"> }) {
  const places = groupByPlace(demand.rows);
  return (
    <div className="space-y-8">
      <section aria-labelledby="demand-totals" className="space-y-2">
        <h2 id="demand-totals" className="text-base font-semibold">
          By product — all places
        </h2>
        <div className="overflow-x-auto rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                <TableHead className="text-right">Standing orders</TableHead>
                <TableHead className="text-right">Drafted</TableHead>
                <TableHead className="text-right">Confirmed</TableHead>
                <TableHead className="text-right">Needs stock</TableHead>
                <TableHead>Shortfall</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {demand.totals.map((total) => (
                <TableRow key={total.product.id} className={cn(isShort(total) && "bg-destructive/5")}>
                  <TableCell>
                    <div className="font-medium">{total.product.name}</div>
                    <div className="font-mono text-xs text-muted-foreground">{total.product.code}</div>
                  </TableCell>
                  <TableCell className="text-right tabular-nums">
                    {quantity(total, total.subscription)}
                  </TableCell>
                  <TableCell className="text-right tabular-nums">{quantity(total, total.drafted)}</TableCell>
                  <TableCell className="text-right tabular-nums">
                    {quantity(total, total.committed)}
                  </TableCell>
                  <TableCell className="text-right font-medium tabular-nums">
                    {quantity(total, total.needsStock)}
                  </TableCell>
                  <TableCell>
                    <Shortfall figure={total} />
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </section>

      {places.map((place) => (
        <section
          key={place.location.id}
          aria-labelledby={`demand-${place.location.id}`}
          className="space-y-2"
        >
          <h2 id={`demand-${place.location.id}`} className="text-base font-semibold">
            {place.location.name}{" "}
            <span className="font-mono text-xs text-muted-foreground">{place.location.code}</span>
            {place.shortCount > 0 && (
              <span className="ml-2 text-sm font-normal text-destructive">
                {place.shortCount === 1 ? "1 product short" : `${place.shortCount} products short`}
              </span>
            )}
          </h2>
          <div className="overflow-x-auto rounded-lg border bg-card">
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Product</TableHead>
                  <TableHead className="text-right">Standing orders</TableHead>
                  <TableHead className="text-right">Drafted</TableHead>
                  <TableHead className="text-right">Confirmed</TableHead>
                  <TableHead className="text-right">Needs stock</TableHead>
                  <TableHead className="text-right">On the shelf</TableHead>
                  <TableHead>Shortfall</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {place.rows.map((row) => (
                  <TableRow key={row.product.id} className={cn(isShort(row) && "bg-destructive/5")}>
                    <TableCell>
                      <div className="font-medium">{row.product.name}</div>
                      <div className="font-mono text-xs text-muted-foreground">{row.product.code}</div>
                    </TableCell>
                    <TableCell className="text-right tabular-nums">
                      {quantity(row, row.subscription)}
                    </TableCell>
                    <TableCell className="text-right tabular-nums">{quantity(row, row.drafted)}</TableCell>
                    <TableCell className="text-right tabular-nums">{quantity(row, row.committed)}</TableCell>
                    <TableCell className="text-right font-medium tabular-nums">
                      {quantity(row, row.needsStock)}
                    </TableCell>
                    <TableCell className="text-right tabular-nums">{quantity(row, row.available)}</TableCell>
                    <TableCell>
                      <Shortfall figure={row} />
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        </section>
      ))}
    </div>
  );
}

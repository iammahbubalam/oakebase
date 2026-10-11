import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { MoneyText } from "@/components/patterns/money-text";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import type { CustomerPriceRow } from "../mappers";

/** Every price set for this customer, by product, newest first. Superseded prices stay: they are history. */
export function PriceHistory({
  rows,
  currency,
  timeZone,
}: {
  rows: CustomerPriceRow[];
  currency: string | null;
  timeZone: string | null;
}) {
  if (rows.length === 0) {
    return (
      <EmptyState title="No special prices yet">
        This customer pays the list price. Set a price below to give them their own.
      </EmptyState>
    );
  }
  return (
    <div className="overflow-x-auto rounded-lg border bg-card">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Product</TableHead>
            <TableHead>Unit</TableHead>
            <TableHead className="text-right">Price</TableHead>
            <TableHead>Starts</TableHead>
            <TableHead className="w-32">Status</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {rows.map((row) => (
            <TableRow
              key={row.id}
              className={row.isCurrent || row.isScheduled ? "" : "text-muted-foreground"}
            >
              <TableCell>
                <div className="font-medium">{row.productName}</div>
                <div className="font-mono text-xs text-muted-foreground">{row.productCode}</div>
              </TableCell>
              <TableCell>{row.uomCode}</TableCell>
              <TableCell className="text-right">
                <MoneyText amount={row.unitPrice} currency={currency} />
              </TableCell>
              <TableCell>
                <DateTimeText instant={row.effectiveFrom} timeZone={timeZone} />
              </TableCell>
              <TableCell>
                {row.isCurrent ? (
                  <StatusBadge label="Current" tone="success" />
                ) : row.isScheduled ? (
                  <StatusBadge label="Scheduled" tone="neutral" />
                ) : (
                  <span className="text-xs">Superseded</span>
                )}
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}

import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import type { StockRulesRow } from "../screen";
import { StockRulesButton } from "./stock-rules-dialog.client";

const INDENT_REM = 1.25;

/** The places that hold stock, each with a button to change its rules — shown to whoever manages the place's container. */
export function StockRulesPage({ rows, organizationId }: { rows: StockRulesRow[]; organizationId: string }) {
  return (
    <>
      <PageHeader title="Stock rules" description="How stock behaves at each place that holds it." />
      {rows.length === 0 ? (
        <EmptyState title="No place holds stock yet.">
          A place must be set up to hold stock (Organization → Locations) before it has stock rules.
        </EmptyState>
      ) : (
        <div className="overflow-x-auto rounded-lg border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Place</TableHead>
                <TableHead className="w-48 text-right">Actions</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {rows.map((row) => (
                <TableRow key={row.id}>
                  <TableCell>
                    <div
                      className="font-medium"
                      style={{ paddingInlineStart: `${row.depth * INDENT_REM}rem` }}
                    >
                      {row.name} <span className="font-mono text-xs text-muted-foreground">{row.code}</span>
                    </div>
                  </TableCell>
                  <TableCell>
                    <div className="flex justify-end">
                      {row.canManage && <StockRulesButton organizationId={organizationId} place={row} />}
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      )}
    </>
  );
}

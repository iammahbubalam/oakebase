import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { MoneyText } from "@/components/patterns/money-text";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { QUANTITY_SCALE, compareDecimals } from "@/domain/decimal";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import {
  realBatchId,
  COUNT_REASONS,
  COUNT_STATUS,
  isCounted,
  varianceSummary,
  type CountActions,
  type StockCount,
} from "../mappers";
import { CountSheet, type CountProduct } from "./count-sheet.client";

const reasonLabel = (reason: string | null) =>
  COUNT_REASONS.find((r) => r.value === reason)?.label ?? reason ?? "—";

/**
 * One count: where and when, what it found, and — while it is open and this person may count — the sheet to fill in. A finished
 * count (posted or cancelled) is read-only. A blind sheet never shows the books' figures, the difference or their value.
 */
export function CountDetail({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  count,
  actions,
  products,
  batchLabels,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  count: StockCount;
  actions: CountActions;
  products: readonly CountProduct[];
  batchLabels: ReadonlyMap<string, string>;
}) {
  const summary = varianceSummary(count);
  const visible = count.bookQuantityVisible;
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/inventory/counts")} className="hover:underline">
          Stock counts
        </Link>
        <span aria-hidden> / </span>
        {count.countNo}
      </nav>
      <PageHeader
        title={`Stock count ${count.countNo}`}
        actions={<StatusBadge {...COUNT_STATUS[count.status]} />}
      />
      <div className="grid gap-6 lg:grid-cols-2">
        <DetailSection title="The count">
          <DetailField label="Place" value={`${count.location.name} (${count.location.code})`} />
          <DetailField
            label="Counted on"
            value={<DateTimeText instant={count.occurredAt} timeZone={timeZone} />}
          />
          <DetailField label="Memo" value={count.memo} />
          {count.postedAt && (
            <DetailField
              label="Posted"
              value={<DateTimeText instant={count.postedAt} timeZone={timeZone} />}
            />
          )}
        </DetailSection>
        {summary && (
          <DetailSection title="What it found">
            <DetailField
              label="Short"
              value={
                <span>
                  {formatQuantity(summary.short)} <span className="text-muted-foreground">worth </span>
                  <MoneyText amount={summary.shortValue} currency={currency} />
                </span>
              }
            />
            <DetailField
              label="Over"
              value={
                <span>
                  {formatQuantity(summary.over)} <span className="text-muted-foreground">worth </span>
                  <MoneyText amount={summary.overValue} currency={currency} />
                </span>
              }
            />
          </DetailSection>
        )}
      </div>

      {actions.edit ? (
        <CountSheet
          key={count.version}
          organizationId={organizationId}
          count={count}
          products={products}
          batchLabels={batchLabels}
          canPost={actions.post}
          canCancel={actions.cancel}
        />
      ) : (
        <div className="mt-6 overflow-x-auto rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                {visible && <TableHead className="text-right">Books said</TableHead>}
                <TableHead className="text-right">Counted</TableHead>
                {visible && <TableHead className="text-right">Difference</TableHead>}
                {visible && <TableHead className="text-right">Worth</TableHead>}
                <TableHead>Reason</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {count.lines.map((line) => {
                const diff = line.variance;
                return (
                  <TableRow key={line.id}>
                    <TableCell>
                      <div className="font-medium">{line.productName}</div>
                      <div className="font-mono text-xs text-muted-foreground">
                        {line.productCode}
                        {realBatchId(line.batchId) && batchLabels.get(line.batchId as string)
                          ? ` · ${batchLabels.get(line.batchId as string)}`
                          : ""}
                      </div>
                    </TableCell>
                    {visible && (
                      <TableCell className="text-right">
                        {line.expectedQuantity === null ? "—" : formatQuantity(line.expectedQuantity)}
                      </TableCell>
                    )}
                    <TableCell className="text-right">
                      {isCounted(line) ? (
                        formatQuantity(line.countedQuantity as string)
                      ) : (
                        <span className="text-muted-foreground">not counted</span>
                      )}
                    </TableCell>
                    {visible && (
                      <TableCell className="text-right">
                        {diff === null
                          ? "—"
                          : compareDecimals(diff, "0", QUANTITY_SCALE) === 0
                            ? "matches"
                            : formatQuantity(diff)}
                      </TableCell>
                    )}
                    {visible && (
                      <TableCell className="text-right">
                        {line.varianceValue === null ? (
                          "—"
                        ) : (
                          <MoneyText amount={line.varianceValue} currency={currency} />
                        )}
                      </TableCell>
                    )}
                    <TableCell>
                      {diff !== null && compareDecimals(diff, "0", QUANTITY_SCALE) < 0
                        ? reasonLabel(line.reason)
                        : "—"}
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </div>
      )}
    </>
  );
}

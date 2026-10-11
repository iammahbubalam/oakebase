import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatDateTime } from "@/domain/datetime";
import { orgPath } from "@/lib/url/org-path";
import { closedCount, type FiscalYear } from "../mappers";
import { NewFiscalYearButton, PeriodActions } from "./fiscal-actions.client";

const STATUS = {
  OPEN: { label: "Open", tone: "success" },
  CLOSED: { label: "Closed", tone: "neutral" },
} as const;

/** Fiscal years and their periods (W-072). Close a period to stop postings dated in it; reopen to allow them. */
export function FiscalPage({
  organizationId,
  orgSlug,
  years,
  suggestedStart,
  canCreate,
  canClose,
  timeZone,
}: {
  organizationId: string;
  orgSlug: string;
  years: FiscalYear[];
  suggestedStart: string;
  canCreate: boolean;
  canClose: boolean;
  timeZone: string | null;
}) {
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/accounting")} className="hover:underline">
          Accounting
        </Link>
        <span aria-hidden> / </span>Fiscal calendar
      </nav>
      <PageHeader
        title="Fiscal calendar"
        description="Posting needs an open fiscal period that covers the date. Closed periods refuse every posting."
        actions={
          canCreate ? (
            <NewFiscalYearButton organizationId={organizationId} suggestedStart={suggestedStart} />
          ) : null
        }
      />
      {years.length === 0 ? (
        <EmptyState title="No fiscal year yet">
          Create one: nothing can be posted until a year covers the date.
        </EmptyState>
      ) : (
        <div className="space-y-6">
          {years.map((year) => (
            <section key={year.id} aria-labelledby={`fy-${year.id}`} className="rounded-lg border bg-card">
              <header className="flex flex-wrap items-baseline justify-between gap-2 border-b p-4">
                <h2 id={`fy-${year.id}`} className="text-base font-semibold">
                  {year.label}
                </h2>
                <p className="text-sm text-muted-foreground">
                  {year.startsOn} to {year.endsOn} · {closedCount(year)} of {year.periods.length} periods
                  closed
                </p>
              </header>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead className="w-16">No.</TableHead>
                    <TableHead>From</TableHead>
                    <TableHead>To</TableHead>
                    <TableHead className="w-24">Status</TableHead>
                    <TableHead>Closed</TableHead>
                    {canClose && <TableHead className="w-28 text-right">Actions</TableHead>}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {year.periods.map((p) => (
                    <TableRow key={p.id}>
                      <TableCell className="tabular-nums">{p.periodNo}</TableCell>
                      <TableCell>{p.startsOn}</TableCell>
                      <TableCell>{p.endsOn}</TableCell>
                      <TableCell>
                        <StatusBadge {...STATUS[p.status]} />
                      </TableCell>
                      <TableCell className="text-sm text-muted-foreground">
                        {p.closedAt ? formatDateTime(p.closedAt, timeZone) : "—"}
                      </TableCell>
                      {canClose && (
                        <TableCell className="text-right">
                          <PeriodActions organizationId={organizationId} period={p} />
                        </TableCell>
                      )}
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </section>
          ))}
        </div>
      )}
    </>
  );
}

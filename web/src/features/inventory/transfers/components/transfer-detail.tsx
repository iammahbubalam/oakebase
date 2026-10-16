import { ArrowRightIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import {
  TRANSFER_STATUS,
  dispatchedLines,
  hasShortage,
  placeLabel,
  type StockTransfer,
  type TransferActions,
} from "../mappers";
import { DispatchForm } from "./dispatch-form.client";
import { ReceiveForm } from "./receive-form.client";
import { EndTransferButtons } from "./end-transfer-buttons.client";

/**
 * One transfer: who asked whom for what, where it stands, and — for the person whose turn it is — the next step:
 * the sender puts stock on the road (or refuses), the requester can withdraw, the receiver counts what arrived.
 */
export function TransferDetail({
  organizationId,
  orgSlug,
  timeZone,
  transfer,
  actions,
  batchTracked,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  transfer: StockTransfer;
  actions: TransferActions;
  /** Product ids that need a batch when they are sent. */
  batchTracked: ReadonlySet<string>;
}) {
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/inventory/transfers")} className="hover:underline">
          Transfers
        </Link>
        <span aria-hidden> / </span>
        {transfer.transferNo}
      </nav>
      <PageHeader
        title={`Transfer ${transfer.transferNo}`}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge {...TRANSFER_STATUS[transfer.status]} />
            {(actions.reject || actions.cancel) && (
              <EndTransferButtons
                organizationId={organizationId}
                transferId={transfer.id}
                transferNo={transfer.transferNo}
                canReject={actions.reject}
                canCancel={actions.cancel}
              />
            )}
          </div>
        }
      />

      <div className="grid gap-6 lg:grid-cols-2">
        <DetailSection title="Where">
          <DetailField
            label="From → To"
            value={
              <span className="inline-flex flex-wrap items-center gap-1.5">
                {placeLabel(transfer.from)}
                <ArrowRightIcon className="size-3.5 text-muted-foreground" aria-label="to" />
                {placeLabel(transfer.to)}
              </span>
            }
          />
          <DetailField
            label="Asked / started"
            value={<DateTimeText instant={transfer.occurredAt} timeZone={timeZone} />}
          />
          <DetailField
            label="Sent"
            value={
              transfer.dispatchedAt ? (
                <DateTimeText instant={transfer.dispatchedAt} timeZone={timeZone} />
              ) : null
            }
          />
          <DetailField
            label="Received"
            value={
              transfer.receivedAt ? <DateTimeText instant={transfer.receivedAt} timeZone={timeZone} /> : null
            }
          />
          <DetailField label="Memo" value={transfer.memo} />
        </DetailSection>
      </div>

      <div className="mt-6 overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Product</TableHead>
              <TableHead className="text-right">Asked</TableHead>
              <TableHead className="text-right">Sent</TableHead>
              <TableHead className="text-right">Received</TableHead>
              <TableHead className="text-right">Lost on the way</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {transfer.lines.map((line) => (
              <TableRow key={line.lineNo}>
                <TableCell>
                  <div className="font-medium">{line.productName}</div>
                  <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
                </TableCell>
                <TableCell className="text-right">{formatQuantity(line.requestedQuantity)}</TableCell>
                <TableCell className="text-right">
                  {line.dispatchedQuantity === null ? "—" : formatQuantity(line.dispatchedQuantity)}
                </TableCell>
                <TableCell className="text-right">
                  {line.receivedQuantity === null ? "—" : formatQuantity(line.receivedQuantity)}
                </TableCell>
                <TableCell className="text-right">
                  {transfer.status === "RECEIVED" ? formatQuantity(line.shortageQuantity) : "—"}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      {transfer.status === "RECEIVED" && hasShortage(transfer) && (
        <p className="mt-2 text-sm text-muted-foreground">
          What did not arrive was written off as <strong>lost in transit</strong> and is in the movement
          ledger.
        </p>
      )}

      {actions.dispatch && (
        <DispatchForm
          organizationId={organizationId}
          timeZone={timeZone}
          transfer={transfer}
          batchTracked={batchTracked}
        />
      )}
      {actions.receive && (
        <ReceiveForm
          organizationId={organizationId}
          timeZone={timeZone}
          transfer={transfer}
          lines={dispatchedLines(transfer)}
        />
      )}
    </>
  );
}

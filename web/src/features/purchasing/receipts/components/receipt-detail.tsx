import Link from "next/link";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { Badge } from "@/components/ui/badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import type { GoodsReceiptDetail } from "../mappers";
import { ReverseReceiptButton } from "./receipt-actions.client";

export function GoodsReceiptDetailView({
  receipt,
  organizationId,
  orgSlug,
  canReceive,
}: {
  receipt: GoodsReceiptDetail;
  organizationId: string;
  orgSlug: string;
  canReceive: boolean;
}) {
  const isReversal = Boolean(receipt.reversalOfId);

  return (
    <>
      <PageHeader
        title={`Goods Receipt ${receipt.grnNo}`}
        actions={
          <div className="flex items-center gap-2">
            {canReceive && !isReversal && (
              <ReverseReceiptButton
                organizationId={organizationId}
                receiptId={receipt.id}
                grnNo={receipt.grnNo}
              />
            )}
            {isReversal ? (
              <Badge variant="outline" className="border-destructive/40 text-destructive">
                Reversal
              </Badge>
            ) : (
              <Badge variant="secondary">Active</Badge>
            )}
          </div>
        }
      />

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Receipt summary">
            <DetailField label="Supplier" value={receipt.supplierName} />
            <DetailField label="GRN number" value={receipt.grnNo} mono />
            <DetailField label="Warehouse" value={receipt.warehouseCode} />
            <DetailField label="Branch" value={receipt.branchCode} />
            <DetailField
              label="Purchase order"
              value={
                <Link
                  href={orgPath(orgSlug, `/purchasing/orders/${receipt.purchaseOrderId}`)}
                  className="font-mono text-primary hover:underline"
                >
                  View PO
                </Link>
              }
            />
            <DetailField label="Occurred at" value={receipt.occurredAt} />
            {receipt.memo && <DetailField label="Memo" value={receipt.memo} />}
          </DetailSection>

          <DetailSection title="Audit metadata">
            <DetailField label="System ID" value={receipt.id} mono />
            <DetailField label="Recorded at" value={receipt.createdAt} />
            {receipt.reversalOfId && <DetailField label="Reversal of" value={receipt.reversalOfId} mono />}
          </DetailSection>
        </div>

        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Line #</TableHead>
                <TableHead>Product</TableHead>
                <TableHead>Unit</TableHead>
                <TableHead>Quantity Received</TableHead>
                <TableHead>Unit Cost</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {receipt.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>{line.lineNo}</TableCell>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{line.uomCode}</TableCell>
                  <TableCell className="font-semibold">{line.quantity}</TableCell>
                  <TableCell>{line.unitCost}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </div>
    </>
  );
}

import { PackageCheckIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { MoneyText } from "@/components/patterns/money-text";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatQuantity } from "@/domain/quantity";
import { baseUnitCode, type WithBaseUnits } from "@/domain/units";
import { orgPath } from "@/lib/url/org-path";
import { canReceiveStatus } from "../commands";
import { PO_STATUS, purchaseOrderLineTotal, purchaseOrderTotal, type PurchaseOrderDetail } from "../mappers";
import { OrderCommands } from "./order-commands.client";

/**
 * One purchase order. The primary action is the next step of the chain: **Receive goods** once the order
 * is approved. Approve/Cancel/Close come from the status table and the user's rights.
 */
export function PurchaseOrderDetail({
  order,
  organizationId,
  orgSlug,
  currency,
  timeZone,
  canApprove,
  canManage,
  canReceive,
}: {
  order: WithBaseUnits<PurchaseOrderDetail>;
  organizationId: string;
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  canApprove: boolean;
  canManage: boolean;
  canReceive: boolean;
}) {
  const showReceive = canReceive && canReceiveStatus(order.status);
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/purchasing/orders")} className="hover:underline">
          Purchase orders
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{order.poNo}</span>
      </nav>
      <PageHeader
        title={`Purchase order ${order.poNo}`}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge {...PO_STATUS[order.status]} />
            {showReceive && (
              <Link
                href={orgPath(orgSlug, `/purchasing/receipts/new?purchaseOrderId=${order.id}`)}
                className={buttonVariants({ size: "sm" })}
              >
                <PackageCheckIcon data-icon="inline-start" />
                Receive goods
              </Link>
            )}
            <OrderCommands
              organizationId={organizationId}
              order={order}
              canApprove={canApprove}
              canManage={canManage}
            />
          </div>
        }
      />
      {order.status === "DRAFT" && (
        <p
          role="status"
          className="mb-4 rounded-lg bg-status-info px-4 py-3 text-sm text-status-info-foreground"
        >
          This order is a draft. Approve it to start receiving goods against it.
        </p>
      )}
      <div className="space-y-6">
        <DetailSection title="Details">
          <DetailField label="Supplier" value={order.supplierName} />
          <DetailField label="Branch" value={order.branchCode} />
          <DetailField
            label="Order date"
            value={<DateTimeText instant={order.occurredAt} timeZone={timeZone} />}
          />
          <DetailField label="Memo" value={order.memo} />
          <DetailField
            label="Total amount"
            value={<MoneyText amount={purchaseOrderTotal(order.lines)} currency={currency} />}
          />
        </DetailSection>

        <div className="overflow-x-auto rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                <TableHead className="text-right">Ordered</TableHead>
                <TableHead className="text-right">Received</TableHead>
                <TableHead className="text-right">Unit cost</TableHead>
                <TableHead className="text-right">Line total</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {order.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>
                    <div className="font-medium">{line.productName}</div>
                    <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
                  </TableCell>
                  <TableCell className="text-right">
                    {formatQuantity(line.orderedQuantity, baseUnitCode(order.baseUnits, line.productId))}
                  </TableCell>
                  <TableCell className="text-right">
                    {formatQuantity(line.receivedQuantity, baseUnitCode(order.baseUnits, line.productId))}
                  </TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.unitCost} currency={currency} />
                  </TableCell>
                  <TableCell className="text-right font-semibold">
                    <MoneyText amount={purchaseOrderLineTotal(line)} currency={currency} />
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </div>
    </>
  );
}

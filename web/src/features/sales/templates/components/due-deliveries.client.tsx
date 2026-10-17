"use client"; // choosing rows and preparing drafts

import Link from "next/link";
import { useState } from "react";
import { toast } from "sonner";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { OpenInMaps } from "@/components/patterns/open-in-maps";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import { SO_STATUS } from "../../orders/mappers";
import type { DueDelivery } from "../mappers";
import { usePrepareDrafts } from "../mutations";

/**
 * What is due on a date. Rows with no order yet can be ticked and turned into draft sales orders in one go (confirming
 * and delivering them is the normal order flow). Rows that already have an order link to it. Preparing twice is
 * harmless: the backend returns the drafts it already made.
 */
export function DueDeliveries({
  organizationId,
  orgSlug,
  date,
  deliveries,
  canPrepare,
}: {
  organizationId: string;
  orgSlug: string;
  date: string;
  deliveries: DueDelivery[];
  canPrepare: boolean;
}) {
  const prepare = usePrepareDrafts(organizationId);
  const pending = deliveries.filter((d) => !d.orderId);
  const [chosen, setChosen] = useState<Set<string>>(() => new Set(pending.map((d) => d.templateId)));
  const [error, setError] = useState<unknown>(null);

  if (deliveries.length === 0) {
    return (
      <EmptyState title="Nothing is due on this date">
        Customers with a standing order that falls on this day appear here.
      </EmptyState>
    );
  }

  const toggle = (id: string) =>
    setChosen((current) => {
      const next = new Set(current);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  const ids = pending.filter((d) => chosen.has(d.templateId)).map((d) => d.templateId);

  async function run() {
    setError(null);
    try {
      const result = await prepare.mutateAsync({ date, templateIds: ids });
      toast.success(
        result.orders.length === 1
          ? "1 draft order prepared"
          : `${result.orders.length} draft orders prepared`,
      );
    } catch (e) {
      setError(e);
    }
  }

  return (
    <div className="space-y-4">
      {error !== null && <ErrorState error={error} onRetry={() => void run()} />}
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              {canPrepare && <TableHead className="w-10" />}
              <TableHead>Customer</TableHead>
              <TableHead>To deliver</TableHead>
              <TableHead>Place</TableHead>
              <TableHead>Order</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {deliveries.map((d) => (
              <TableRow key={d.templateId}>
                {canPrepare && (
                  <TableCell>
                    {!d.orderId && (
                      <input
                        type="checkbox"
                        aria-label={`Prepare an order for ${d.customerName}`}
                        checked={chosen.has(d.templateId)}
                        onChange={() => toggle(d.templateId)}
                      />
                    )}
                  </TableCell>
                )}
                <TableCell>
                  <div className="font-medium">{d.customerName}</div>
                  <div className="font-mono text-xs text-muted-foreground">{d.customerCode}</div>
                  <OpenInMaps point={d.deliveryPoint} />
                </TableCell>
                <TableCell className="text-sm">
                  {d.lines.map((line) => (
                    <div key={line.productId}>
                      {formatQuantity(line.quantity)} {line.uomCode} {line.productName}
                    </div>
                  ))}
                </TableCell>
                <TableCell className="font-mono text-xs">{d.locationCode}</TableCell>
                <TableCell>
                  {d.orderId ? (
                    <Link
                      className="font-mono text-xs underline"
                      href={orgPath(orgSlug, `/sales/orders/${d.orderId}`)}
                    >
                      {d.orderNo}
                      {d.orderStatus ? ` · ${SO_STATUS[d.orderStatus].label}` : ""}
                    </Link>
                  ) : (
                    <span className="text-xs text-muted-foreground">Not prepared</span>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      {canPrepare && pending.length > 0 && (
        <Button disabled={ids.length === 0 || prepare.isPending} onClick={() => void run()}>
          {prepare.isPending
            ? "Preparing…"
            : ids.length === 1
              ? "Prepare 1 draft order"
              : `Prepare ${ids.length} draft orders`}
        </Button>
      )}
    </div>
  );
}

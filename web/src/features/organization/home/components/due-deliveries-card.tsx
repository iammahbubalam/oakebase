import Link from "next/link";
import { OpenInMaps } from "@/components/patterns/open-in-maps";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { orgPath } from "@/lib/url/org-path";

export type DueDeliveryItem = {
  templateId: string;
  customerId: string;
  customerCode: string;
  customerName: string;
  lines: { productId: string; productName: string; quantity: string }[];
  orderId: string | null;
  orderNo: string | null;
  orderStatus: string | null;
  deliveryPoint?: { latitude: string; longitude: string } | null;
};

export function DueDeliveriesCard({
  orgSlug,
  deliveries,
}: {
  orgSlug: string;
  deliveries: DueDeliveryItem[];
}) {
  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Today&apos;s scheduled deliveries</CardTitle>
        <CardDescription>
          Recurring deliveries due today across customer accounts.{" "}
          <Link href={orgPath(orgSlug, "/sales/due")} className="underline">
            Prepare orders
          </Link>
        </CardDescription>
      </CardHeader>
      <CardContent>
        {deliveries.length === 0 ? (
          <p className="text-sm text-muted-foreground">No recurring deliveries scheduled for today.</p>
        ) : (
          <div className="divide-y text-sm">
            {deliveries.map((d) => (
              <div
                key={d.templateId}
                className="flex items-center justify-between py-2.5 first:pt-0 last:pb-0"
              >
                <div>
                  <span className="font-medium text-foreground">{d.customerName}</span>
                  <span className="ml-2 font-mono text-xs text-muted-foreground">{d.customerCode}</span>
                  <div className="text-xs text-muted-foreground">
                    {d.lines?.length ?? 0} {(d.lines?.length ?? 0) === 1 ? "item" : "items"}
                  </div>
                  <OpenInMaps point={d.deliveryPoint} />
                </div>
                <div>
                  {d.orderId ? (
                    <Link
                      href={orgPath(orgSlug, `/sales/orders/${d.orderId}`)}
                      className="font-mono text-xs text-primary hover:underline"
                    >
                      {d.orderNo ?? "View order"} {d.orderStatus ? `(${d.orderStatus})` : ""}
                    </Link>
                  ) : (
                    <span className="text-xs text-muted-foreground">Order pending</span>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </CardContent>
    </Card>
  );
}

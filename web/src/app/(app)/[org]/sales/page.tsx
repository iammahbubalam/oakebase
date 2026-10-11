import {
  BanknoteIcon,
  CalendarClockIcon,
  ReceiptTextIcon,
  ShoppingCartIcon,
  TruckIcon,
  ZapIcon,
} from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { canReadSales, canReadSalesFinance, canSellAnywhere } from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Sales" };

const SECTIONS = [
  {
    title: "Quick sale",
    href: "/sales/quick-sale",
    description: "Sell at the counter in one step: order, delivery, invoice and receipt together.",
    icon: ZapIcon,
    sell: true,
  },
  {
    title: "Due deliveries",
    href: "/sales/due",
    description: "Standing orders due today or any day: prepare them as draft orders.",
    icon: CalendarClockIcon,
  },
  {
    title: "Sales orders",
    href: "/sales/orders",
    description: "Take orders, price them, confirm to reserve stock.",
    icon: ShoppingCartIcon,
  },
  {
    title: "Deliveries",
    href: "/sales/deliveries",
    description: "Send goods out against confirmed orders, in full or in parts.",
    icon: TruckIcon,
  },
  {
    title: "Sales invoices",
    href: "/sales/invoices",
    description: "Bill customers for delivered goods.",
    icon: ReceiptTextIcon,
    finance: true,
  },
  {
    title: "Customer receipts",
    href: "/sales/receipts",
    description: "Record the money customers pay against invoices.",
    icon: BanknoteIcon,
    finance: true,
  },
] as const;

/** The Sales hub: where each step of the order-to-cash chain lives. */
export default async function SalesHubRoute({ params }: PageProps<"/[org]/sales">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="sales" />;
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title="Sales"
        description="Orders, deliveries, invoices and customer receipts — one step after the other."
      />
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {SECTIONS.filter(
          (section) =>
            (!("finance" in section) || canReadSalesFinance(session, organization.id)) &&
            (!("sell" in section) || canSellAnywhere(session, organization.id)),
        ).map((section) => {
          const Icon = section.icon;
          return (
            <Link key={section.href} href={orgPath(organization.slug, section.href)} className="group block">
              <Card className="h-full transition-shadow hover:shadow-md">
                <CardHeader>
                  <div className="flex items-center gap-3">
                    <div className="rounded-md border p-2 text-muted-foreground group-hover:text-primary">
                      <Icon className="size-5" aria-hidden />
                    </div>
                    <CardTitle className="group-hover:text-primary group-hover:underline">
                      {section.title}
                    </CardTitle>
                  </div>
                </CardHeader>
                <CardContent>
                  <p className="text-xs text-muted-foreground">{section.description}</p>
                </CardContent>
              </Card>
            </Link>
          );
        })}
      </div>
    </div>
  );
}

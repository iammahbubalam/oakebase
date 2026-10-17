import {
  BanknoteIcon,
  CalendarClockIcon,
  ChartNoAxesColumnIcon,
  ReceiptTextIcon,
  ShoppingCartIcon,
  TruckIcon,
  ZapIcon,
} from "lucide-react";
import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { HubGrid } from "@/components/patterns/hub-grid";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { canReadSales, canReadSalesFinance, canSellAnywhere } from "@/features/sales/server";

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
    title: "Next-day demand",
    href: "/sales/demand",
    description: "What is wanted on a day, place by place, against the shelf — and what is short.",
    icon: ChartNoAxesColumnIcon,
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
      <HubGrid
        orgSlug={organization.slug}
        what="sales"
        cards={SECTIONS.filter(
          (section) =>
            (!("finance" in section) || canReadSalesFinance(session, organization.id)) &&
            (!("sell" in section) || canSellAnywhere(session, organization.id)),
        )}
      />
    </div>
  );
}

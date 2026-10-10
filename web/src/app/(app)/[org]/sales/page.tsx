import { ShoppingCartIcon, TruckIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { canReadSales } from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Sales" };

const SECTIONS = [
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
        description="Orders, deliveries and — soon — invoices and customer receipts."
      />
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {SECTIONS.map((section) => {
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

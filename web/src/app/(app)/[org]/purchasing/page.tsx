import {
  CreditCardIcon,
  FileCheckIcon,
  FileSpreadsheetIcon,
  PackageCheckIcon,
  ShoppingBagIcon,
} from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { canReadPurchasing, canReadPurchasingFinance } from "@/features/purchasing/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Purchasing" };

export default async function PurchasingHubRoute({ params }: PageProps<"/[org]/purchasing">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="accessing purchasing" />;
  }

  const sections = [
    {
      title: "Purchase orders",
      href: "/purchasing/orders",
      description: "Draft, approve, and track supplier purchase orders.",
      icon: ShoppingBagIcon,
    },
    {
      title: "Goods receipts",
      href: "/purchasing/receipts",
      description: "Receive warehouse goods against approved purchase orders.",
      icon: PackageCheckIcon,
    },
    {
      title: "Supplier invoices",
      finance: true,
      href: "/purchasing/invoices",
      description: "Record and match vendor invoices against goods receipts.",
      icon: FileSpreadsheetIcon,
    },
    {
      title: "Supplier payments",
      finance: true,
      href: "/purchasing/payments",
      description: "Settle accounts payable against invoices or direct purchases.",
      icon: CreditCardIcon,
    },
    {
      title: "Direct purchases",
      href: "/purchasing/direct",
      description: "Record informal on-the-spot purchases without a purchase order.",
      icon: FileCheckIcon,
    },
  ];

  // Invoices and payments are read at the organization only (core SupplierInvoiceService/SupplierPaymentService).
  const visible = sections.filter(
    (section) => !section.finance || canReadPurchasingFinance(session, organization.id),
  );

  return (
    <div className="space-y-6">
      <PageHeader
        title="Purchasing"
        description="Manage purchase orders, goods receipts, supplier invoices, payments, and direct purchases."
      />

      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {visible.map((section) => {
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

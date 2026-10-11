import {
  CreditCardIcon,
  FileCheckIcon,
  FileSpreadsheetIcon,
  PackageCheckIcon,
  ShoppingBagIcon,
} from "lucide-react";
import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { HubGrid } from "@/components/patterns/hub-grid";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { canReadPurchasing, canReadPurchasingFinance } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Purchasing" };

export default async function PurchasingHubRoute({ params }: PageProps<"/[org]/purchasing">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="purchasing" />;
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

      <HubGrid orgSlug={organization.slug} what="purchasing" cards={visible} />
    </div>
  );
}

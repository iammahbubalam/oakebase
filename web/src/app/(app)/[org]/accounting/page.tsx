import { BookOpenIcon, CalendarDaysIcon, ListTreeIcon, ScaleIcon } from "lucide-react";
import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { HubGrid } from "@/components/patterns/hub-grid";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { canReadAccounting } from "@/features/accounting/server";

export const metadata: Metadata = { title: "Accounting" };

const SECTIONS = [
  {
    title: "Journal",
    href: "/accounting/journal",
    description: "Every posting to the books, with its lines. Post a manual entry or reverse one.",
    icon: BookOpenIcon,
  },
  {
    title: "Trial balance",
    href: "/accounting/trial-balance",
    description: "What each account has taken on each side in a fiscal year, and whether the books agree.",
    icon: ScaleIcon,
  },
  {
    title: "Chart of accounts",
    href: "/accounting/accounts",
    description: "The accounts, as a tree. The role says which automatic posting lands on an account.",
    icon: ListTreeIcon,
  },
  {
    title: "Fiscal calendar",
    href: "/accounting/fiscal",
    description: "Fiscal years and their periods. Close a period to stop postings dated in it.",
    icon: CalendarDaysIcon,
  },
] as const;

/** The Accounting hub: where each part of the books lives. */
export default async function AccountingHubRoute({ params }: PageProps<"/[org]/accounting">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadAccounting(session, organization.id)) {
    return <NoPermission what="accounting" />;
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title="Accounting"
        description="The books: journal, trial balance, chart of accounts and fiscal periods."
      />
      <HubGrid orgSlug={organization.slug} what="accounting" cards={SECTIONS} />
    </div>
  );
}

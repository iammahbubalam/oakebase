import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { StockRulesPage } from "@/features/inventory";
import { canManageStockRulesAnywhere, loadStockRulesScreen } from "@/features/inventory/server";

export const metadata: Metadata = { title: "Stock rules" };

export default async function StockRulesRoute({ params }: PageProps<"/[org]/inventory/settings">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canManageStockRulesAnywhere(session, organization.id)) {
    return <NoPermission what="changing stock rules" />;
  }

  const rows = await attempt(() => loadStockRulesScreen(session, organization.id));
  if (!rows.ok) return <ErrorState error={rows.error} />;
  return <StockRulesPage rows={rows.data} organizationId={organization.id} />;
}

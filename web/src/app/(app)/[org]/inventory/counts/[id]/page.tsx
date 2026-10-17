import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CountDetail } from "@/features/inventory";
import { countActions, canUseCountsAnywhere, loadBatchLabels, loadCount } from "@/features/inventory/server";
import { isUuid } from "@/lib/url/ids";

export const metadata: Metadata = { title: "Stock count" };

export default async function CountDetailRoute({ params }: PageProps<"/[org]/inventory/counts/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canUseCountsAnywhere(session, organization.id)) return <NoPermission what="stock counts" />;

  const loaded = await attempt(() => loadCount(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const count = loaded.data;
  const actions = countActions(session, organization.id, count);

  // Batch names are for display; products are searched as the person adds rows.
  const batchLabels = await loadBatchLabels(count);

  return (
    <CountDetail
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      currency={organization.baseCurrency}
      count={count}
      actions={actions}
      batchLabels={batchLabels}
    />
  );
}

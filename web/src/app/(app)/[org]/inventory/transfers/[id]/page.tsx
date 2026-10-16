import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadProductOptions } from "@/features/catalog/server";
import { TransferDetail } from "@/features/inventory";
import { canUseTransfersAnywhere, loadTransfer, transferActions } from "@/features/inventory/server";
import { isUuid } from "@/lib/url/ids";

export const metadata: Metadata = { title: "Stock transfer" };

export default async function TransferDetailRoute({ params }: PageProps<"/[org]/inventory/transfers/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canUseTransfersAnywhere(session, organization.id)) {
    return <NoPermission what="stock transfers" />;
  }

  const loaded = await attempt(() => loadTransfer(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const transfer = loaded.data;
  const actions = transferActions(session, organization.id, transfer);

  // Which products need a batch when they are sent: only read when this person is the one who sends.
  const products = actions.dispatch ? await attempt(() => loadProductOptions(organization.id)) : null;
  const batchTracked = new Set(
    products?.ok ? products.data.filter((p) => p.batchTracked).map((p) => p.id) : [],
  );

  return (
    <TransferDetail
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      transfer={transfer}
      actions={actions}
      batchTracked={batchTracked}
    />
  );
}

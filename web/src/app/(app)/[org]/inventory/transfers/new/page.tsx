import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadProductOptions } from "@/features/catalog/server";
import { TransferForm } from "@/features/inventory";
import {
  canOpenTransferAnywhere,
  canReceiveAt,
  canRequestInto,
  canSendFrom,
  loadStockLocations,
} from "@/features/inventory/server";

export const metadata: Metadata = { title: "New stock transfer" };

export default async function NewTransferRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/transfers/new">) {
  const [{ org }, { fromLocationId, toLocationId, mode }] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canOpenTransferAnywhere(session, organization.id)) {
    return <NoPermission what="starting stock transfers" />;
  }

  const [places, products] = await Promise.all([
    attempt(() => loadStockLocations(organization.id)),
    attempt(() => loadProductOptions(organization.id)),
  ]);
  if (!places.ok) return <ErrorState error={places.error} />;
  if (!products.ok) return <ErrorState error={products.error} />;

  return (
    <TransferForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      places={places.data}
      // Asking needs TRANSFER_REQUEST at the receiving end, sending TRANSFER_DISPATCH at the sending end.
      requestInto={places.data.filter((p) => canRequestInto(session, organization.id, p.id))}
      sendFrom={places.data.filter((p) => canSendFrom(session, organization.id, p.id))}
      // Moving now needs the receiving right too (TRANSFER_RECEIVE) at the other end.
      receiveAt={places.data.filter((p) => canReceiveAt(session, organization.id, p.id))}
      products={products.data.map((p) => ({ id: p.id, label: `${p.code} — ${p.name}`, keys: [p.code] }))}
      defaults={{
        mode: mode === "SEND" || mode === "REQUEST" || mode === "MOVE" ? mode : undefined,
        fromLocationId: typeof fromLocationId === "string" ? fromLocationId : undefined,
        toLocationId: typeof toLocationId === "string" ? toLocationId : undefined,
      }}
    />
  );
}

"use client"; // wires the product's archive/activate calls into the shared lifecycle button

import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { useSetProductStatus } from "../mutations";

/** *Archive* / *Activate* for a product (W-031). */
export function ProductStatusButton({
  organizationId,
  product,
}: {
  organizationId: string;
  product: { id: string; code: string; name: string; archived: boolean };
}) {
  const mutation = useSetProductStatus(organizationId, product.id);
  return (
    <LifecycleButton
      label={product.code}
      noun="product"
      archived={product.archived}
      onArchive={() => mutation.mutateAsync("archive")}
      onActivate={() => mutation.mutateAsync("activate")}
      consequence={
        <p>
          <strong className="text-foreground">{product.name}</strong> will no longer be offered on new orders,
          receipts or transfers. Its history stays, and you can activate it again at any time.
        </p>
      }
    />
  );
}

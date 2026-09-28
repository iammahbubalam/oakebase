"use client"; // archive/activate are clicks with a confirmation and a pending state

import { ArchiveIcon, ArchiveRestoreIcon } from "lucide-react";
import { useRouter } from "next/navigation";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { isApiError } from "@/data/api/errors";
import { describe } from "@/lib/errors/describe";
import { useSetProductStatus } from "../mutations";

/**
 * *Archive* (with a confirmation naming the product) or *Activate* (W-031). Master data is never
 * deleted (rule A7). If another tab already did it, the backend answers 409 ALREADY_ARCHIVED /
 * ALREADY_ACTIVE — that is the state the user wanted, so the page just refreshes and says so.
 */
export function ProductStatusButton({
  organizationId,
  product,
}: {
  organizationId: string;
  product: { id: string; code: string; name: string; archived: boolean };
}) {
  const router = useRouter();
  const mutation = useSetProductStatus(organizationId, product.id);

  async function run(to: "archive" | "activate") {
    try {
      await mutation.mutateAsync(to);
      toast.success(to === "archive" ? `${product.code} archived` : `${product.code} is active again`);
    } catch (error) {
      if (
        isApiError(error) &&
        (error.code === "COMMON.ALREADY_ARCHIVED" || error.code === "COMMON.ALREADY_ACTIVE")
      ) {
        router.refresh();
        toast.info(
          error.code === "COMMON.ALREADY_ARCHIVED" ? "It was already archived." : "It was already active.",
        );
        return;
      }
      throw error;
    }
  }

  if (product.archived) {
    return (
      <Button
        size="sm"
        variant="outline"
        disabled={mutation.isPending}
        aria-busy={mutation.isPending}
        onClick={() => run("activate").catch((e: unknown) => toast.error(describe(e).title))}
      >
        <ArchiveRestoreIcon data-icon="inline-start" />
        Activate
      </Button>
    );
  }

  return (
    <ConfirmDialog
      trigger={
        <Button size="sm" variant="outline">
          <ArchiveIcon data-icon="inline-start" />
          Archive
        </Button>
      }
      title={`Archive ${product.code}?`}
      confirmLabel="Archive product"
      destructive
      onConfirm={() => run("archive")}
    >
      <p>
        <strong className="text-foreground">{product.name}</strong> will no longer be offered on new orders,
        receipts or transfers. Its history stays, and you can activate it again at any time.
      </p>
    </ConfirmDialog>
  );
}

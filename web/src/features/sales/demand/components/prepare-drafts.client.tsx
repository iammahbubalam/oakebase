"use client"; // a confirmation, then one or more writes

import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { formatCalendarDate } from "@/domain/datetime";
import { usePrepareAllDrafts } from "../mutations";

/**
 * "Prepare N drafts" for the standing orders due on the day that have none yet. It creates draft sales orders only: a draft
 * reserves nothing and checks no credit until someone confirms it. Preparing twice is harmless (the backend returns the drafts
 * it already made).
 */
export function PrepareDrafts({
  organizationId,
  date,
  templateIds,
}: {
  organizationId: string;
  date: string;
  templateIds: readonly string[];
}) {
  const prepare = usePrepareAllDrafts(organizationId);
  const count = templateIds.length;
  if (count === 0) return null;
  const label = count === 1 ? "Prepare 1 draft order" : `Prepare ${count} draft orders`;
  return (
    <ConfirmDialog
      trigger={<Button variant="outline">{label}</Button>}
      title={label}
      confirmLabel={label}
      onConfirm={async () => {
        const made = await prepare.mutateAsync({ date, templateIds });
        toast.success(made === 1 ? "1 draft order prepared" : `${made} draft orders prepared`);
      }}
    >
      Standing orders due on {formatCalendarDate(date)} become draft sales orders. A draft reserves no stock
      and checks no credit; confirm each order as usual when you are ready.
    </ConfirmDialog>
  );
}

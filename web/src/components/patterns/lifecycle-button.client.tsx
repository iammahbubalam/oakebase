"use client"; // archive/activate are clicks with a confirmation and a pending state

import { ArchiveIcon, ArchiveRestoreIcon } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { isApiError } from "@/data/api/errors";
import { describe } from "@/lib/errors/describe";
import { ConfirmDialog } from "./confirm-dialog.client";

/**
 * *Archive* (behind a confirmation that names the record and says what changes) or *Activate* for
 * any master data (rule A7: never deleted). If another tab already did it, the backend answers 409
 * `COMMON.ALREADY_ARCHIVED` / `ALREADY_ACTIVE` — the state the user wanted — so the page refreshes
 * and a toast says so instead of an error. Each area passes its own two API calls.
 */
export function LifecycleButton({
  label,
  noun,
  archived,
  consequence,
  onArchive,
  onActivate,
  size = "sm",
}: {
  /** How the record is named in the dialog and toasts: "MILK-1L", "category DAIRY". */
  label: string;
  /** What kind of record, for the verb on the button: "product" → "Archive product". */
  noun: string;
  archived: boolean;
  /** What archiving changes, in plain words (server-rendered text is fine). */
  consequence: React.ReactNode;
  onArchive: () => Promise<unknown>;
  onActivate: () => Promise<unknown>;
  size?: "sm" | "xs";
}) {
  const router = useRouter();
  const [activating, setActivating] = useState(false);

  async function run(action: () => Promise<unknown>, done: string) {
    try {
      await action();
      toast.success(done);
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

  if (archived) {
    return (
      <Button
        size={size}
        variant="outline"
        disabled={activating}
        aria-busy={activating}
        onClick={async () => {
          setActivating(true);
          await run(onActivate, `${label} is active again`).catch((e: unknown) =>
            toast.error(describe(e).title),
          );
          setActivating(false);
        }}
      >
        <ArchiveRestoreIcon data-icon="inline-start" />
        Activate
      </Button>
    );
  }

  return (
    <ConfirmDialog
      trigger={
        <Button size={size} variant="outline">
          <ArchiveIcon data-icon="inline-start" />
          Archive
        </Button>
      }
      title={`Archive ${label}?`}
      confirmLabel={`Archive ${noun}`}
      destructive
      onConfirm={() => run(onArchive, `${label} archived`)}
    >
      {consequence}
    </ConfirmDialog>
  );
}

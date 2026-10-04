import { Loader2Icon } from "lucide-react";
import Link from "next/link";
import type { Route } from "next";
import { Button, buttonVariants } from "@/components/ui/button";
import { cn } from "@/lib/cn";

/**
 * The end of every form: Save (disabled with a spinner while saving — rule E3) and Cancel, either a
 * button (dialogs) or a link back (pages).
 */
export function FormActions({
  submitLabel,
  pending,
  onCancel,
  cancelHref,
  align = "end",
}: {
  submitLabel: string;
  pending: boolean;
  onCancel?: () => void;
  cancelHref?: Route;
  align?: "start" | "end";
}) {
  const save = (
    <Button type="submit" disabled={pending} aria-busy={pending}>
      {pending && <Loader2Icon className="animate-spin" data-icon="inline-start" />}
      {submitLabel}
    </Button>
  );
  const cancel = cancelHref ? (
    <Link href={cancelHref} className={buttonVariants({ variant: "outline" })}>
      Cancel
    </Link>
  ) : onCancel ? (
    <Button type="button" variant="outline" onClick={onCancel}>
      Cancel
    </Button>
  ) : null;
  return (
    <div className={cn("flex gap-2", align === "end" ? "justify-end" : "justify-start")}>
      {align === "end" ? (
        <>
          {cancel}
          {save}
        </>
      ) : (
        <>
          {save}
          {cancel}
        </>
      )}
    </div>
  );
}

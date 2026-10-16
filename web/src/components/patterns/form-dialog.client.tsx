"use client"; // a dialog: open state and focus

import { useState } from "react";
import { cn } from "@/lib/cn";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";

/**
 * A small form in a dialog — create/edit for master data with a handful of fields (units,
 * categories, tax codes), where a separate page would be heavier than the task. The form receives
 * `close` and calls it after a successful save; Escape and the close button cancel.
 */
export function FormDialog({
  trigger,
  title,
  description,
  size = "md",
  children,
}: {
  trigger: React.ReactElement;
  title: string;
  description?: string;
  /** `lg` for a form with sections (a place, a role); both scroll when taller than the screen. */
  size?: "md" | "lg";
  children: (close: () => void) => React.ReactNode;
}) {
  const [open, setOpen] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger render={trigger} />
      <DialogContent
        className={cn(
          "max-h-[calc(100dvh-2rem)] overflow-y-auto",
          size === "lg" ? "sm:max-w-2xl" : "sm:max-w-md",
        )}
      >
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          {description && <DialogDescription>{description}</DialogDescription>}
        </DialogHeader>
        {/* Mounted only while open: each opening is a new intent with a fresh Idempotency-Key. */}
        {open && children(() => setOpen(false))}
      </DialogContent>
    </Dialog>
  );
}

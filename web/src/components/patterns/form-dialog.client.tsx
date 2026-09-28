"use client"; // a dialog: open state and focus

import { useState } from "react";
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
  children,
}: {
  trigger: React.ReactElement;
  title: string;
  description?: string;
  children: (close: () => void) => React.ReactNode;
}) {
  const [open, setOpen] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger render={trigger} />
      <DialogContent className="sm:max-w-md">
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

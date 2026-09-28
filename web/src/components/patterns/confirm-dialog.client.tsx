"use client"; // a dialog: open state, focus, pending state

import { AlertDialog } from "@base-ui/react/alert-dialog";
import { Loader2Icon } from "lucide-react";
import { useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { FormError } from "./form-error";

/**
 * Confirms a command that matters (W-022, `ui-ux-patterns.md` → Confirmations): the consequence in
 * plain words (`children`), a verb on the button ("Archive product", not "OK"), Cancel focused first
 * for destructive commands, both buttons disabled while it runs, and the error shown in the dialog.
 * `onConfirm` rejecting keeps the dialog open; resolving closes it.
 */
export function ConfirmDialog({
  trigger,
  title,
  confirmLabel,
  destructive = false,
  onConfirm,
  children,
}: {
  trigger: React.ReactElement;
  title: string;
  confirmLabel: string;
  destructive?: boolean;
  onConfirm: () => Promise<unknown>;
  children: React.ReactNode;
}) {
  const [open, setOpen] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const cancel = useRef<HTMLButtonElement>(null);

  async function confirm() {
    setPending(true);
    setError(null);
    try {
      await onConfirm();
      setOpen(false);
    } catch (e) {
      setError(e);
    } finally {
      setPending(false);
    }
  }

  return (
    <AlertDialog.Root
      open={open}
      onOpenChange={(next) => {
        if (pending) return; // no closing half-way through a command
        setOpen(next);
        if (!next) setError(null);
      }}
    >
      <AlertDialog.Trigger render={trigger} />
      <AlertDialog.Portal>
        <AlertDialog.Backdrop className="fixed inset-0 z-50 bg-black/20" />
        <AlertDialog.Popup
          initialFocus={destructive ? cancel : undefined}
          className="fixed top-1/2 left-1/2 z-50 grid w-[calc(100%-2rem)] max-w-md -translate-x-1/2 -translate-y-1/2 gap-3 rounded-xl bg-popover p-5 text-sm text-popover-foreground shadow-lg ring-1 ring-foreground/10 outline-none"
        >
          <AlertDialog.Title className="text-base font-semibold">{title}</AlertDialog.Title>
          <AlertDialog.Description render={<div />} className="text-muted-foreground">
            {children}
          </AlertDialog.Description>
          {error !== null && <FormError error={error} />}
          <div className="mt-2 flex justify-end gap-2">
            <AlertDialog.Close
              render={<Button ref={cancel} variant="outline" size="sm" disabled={pending} />}
            >
              Cancel
            </AlertDialog.Close>
            <Button
              size="sm"
              variant={destructive ? "destructive" : "default"}
              disabled={pending}
              aria-busy={pending}
              onClick={() => void confirm()}
            >
              {pending && <Loader2Icon className="animate-spin" data-icon="inline-start" />}
              {confirmLabel}
            </Button>
          </div>
        </AlertDialog.Popup>
      </AlertDialog.Portal>
    </AlertDialog.Root>
  );
}

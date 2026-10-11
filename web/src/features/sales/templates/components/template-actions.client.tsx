"use client"; // command buttons open a confirmation and run a mutation

import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { Button } from "@/components/ui/button";
import { TEMPLATE_COMMAND, templateCommands } from "../commands";
import type { TemplateStatus } from "../mappers";
import { useTemplateCommand } from "../mutations";

/** Pause, resume or archive — the ones this status allows. A refusal from the backend is shown in the dialog. */
export function TemplateActions({
  organizationId,
  template,
}: {
  organizationId: string;
  template: { id: string; status: TemplateStatus };
}) {
  const command = useTemplateCommand(organizationId, template.id);
  const allowed = templateCommands(template.status);
  if (allowed.length === 0) return null;
  return (
    <div className="flex gap-2">
      {allowed.map((name) => {
        const meta = TEMPLATE_COMMAND[name];
        return (
          <ConfirmDialog
            key={name}
            title={meta.title}
            confirmLabel={meta.label}
            destructive={meta.destructive}
            trigger={
              <Button size="sm" variant="outline">
                {meta.label}
              </Button>
            }
            onConfirm={async () => {
              await command.mutateAsync(name);
              toast.success(`Standing order ${meta.done}`);
            }}
          >
            {meta.consequence}
          </ConfirmDialog>
        );
      })}
    </div>
  );
}

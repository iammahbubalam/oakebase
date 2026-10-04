"use client"; // pipeline commands and archive/activate are clicks with pending states

import { useRouter } from "next/navigation";
import { toast } from "sonner";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import { isApiError } from "@/data/api/errors";
import { describe } from "@/lib/errors/describe";
import { useCustomerStageCommand, useSetCustomerStatus } from "../mutations";
import { STAGE_COMMAND, stageCommands, type CustomerStage, type StageCommand } from "../stage";

/**
 * The customer's commands: only the pipeline moves legal from its stage (`stageCommands`, the
 * backend's table), then Archive/Activate. If another tab moved the customer first, the backend
 * refuses (`CUSTOMER.INVALID_STAGE_TRANSITION`) — the page refreshes to the real stage and says so.
 */
export function CustomerActions({
  organizationId,
  customer,
}: {
  organizationId: string;
  customer: { id: string; code: string; name: string; stage: CustomerStage; archived: boolean };
}) {
  const router = useRouter();
  const stage = useCustomerStageCommand(organizationId, customer.id);
  const status = useSetCustomerStatus(organizationId, customer.id);

  async function run(command: StageCommand) {
    try {
      await stage.mutateAsync(command);
      toast.success(`${customer.code} ${STAGE_COMMAND[command].done}`);
    } catch (error) {
      if (isApiError(error) && error.code === "CUSTOMER.INVALID_STAGE_TRANSITION") {
        router.refresh();
        toast.info("The customer's stage had already changed — showing it now.");
        return;
      }
      toast.error(describe(error).title);
    }
  }

  return (
    <div className="flex flex-wrap gap-2">
      {stageCommands(customer.stage, customer.archived).map((command) => (
        <Button
          key={command}
          size="sm"
          variant={command === "convert" ? "default" : "outline"}
          disabled={stage.isPending}
          aria-busy={stage.isPending && stage.variables === command}
          onClick={() => void run(command)}
        >
          {STAGE_COMMAND[command].label}
        </Button>
      ))}
      <LifecycleButton
        label={customer.code}
        noun="customer"
        archived={customer.archived}
        onArchive={() => status.mutateAsync("archive")}
        onActivate={() => status.mutateAsync("activate")}
        consequence={
          <p>
            <strong className="text-foreground">{customer.name}</strong> can no longer be sold to or edited.
            Their orders, invoices and balance stay. You can activate them again at any time.
          </p>
        }
      />
    </div>
  );
}

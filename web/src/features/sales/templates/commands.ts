import type { TemplateStatus } from "./mappers";
import type { TemplateCommand } from "./mutations";

/** Which commands a standing order's status allows — a mirror of the backend (pause an ACTIVE, resume a PAUSED, archive a live one). */
export function templateCommands(status: TemplateStatus): TemplateCommand[] {
  switch (status) {
    case "ACTIVE":
      return ["pause", "archive"];
    case "PAUSED":
      return ["resume", "archive"];
    case "ARCHIVED":
      return [];
    default: {
      const unreachable: never = status;
      return unreachable;
    }
  }
}

export const TEMPLATE_COMMAND = {
  pause: {
    label: "Pause",
    title: "Pause this standing order?",
    destructive: false,
    consequence: "Nothing will be due for this customer until you resume it. The schedule is kept.",
    done: "paused",
  },
  resume: {
    label: "Resume",
    title: "Resume this standing order?",
    destructive: false,
    consequence: "Deliveries become due again from the schedule.",
    done: "resumed",
  },
  archive: {
    label: "Archive",
    title: "Archive this standing order?",
    destructive: true,
    consequence:
      "An archived standing order cannot be edited or used again. To deliver regularly again, create a new one.",
    done: "archived",
  },
} as const satisfies Record<
  TemplateCommand,
  { label: string; title: string; destructive: boolean; consequence: string; done: string }
>;

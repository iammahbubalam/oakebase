"use client"; // switches between reading and editing

import { PencilIcon } from "lucide-react";
import { useState } from "react";
import { EmptyState } from "@/components/patterns/empty-state";
import { Button } from "@/components/ui/button";
import type { Template } from "../mappers";
import { TemplateActions } from "./template-actions.client";
import { TemplateForm } from "./template-form.client";
import { TemplateView } from "./template-view";

type FormProps = Omit<React.ComponentProps<typeof TemplateForm>, "template" | "onDone">;

/**
 * A customer's standing order. With none: the form to create one (or, without permission, a plain note). With a
 * live one: its schedule, *Edit*, and pause / resume / archive. An archived one cannot be changed, only read.
 */
export function StandingOrder({
  template,
  canManage,
  ...form
}: { template: Template | null; canManage: boolean } & FormProps) {
  const [editing, setEditing] = useState(false);

  if (!template) {
    return canManage ? (
      <TemplateForm {...form} />
    ) : (
      <EmptyState title="No standing order">This customer has no regular deliveries set up.</EmptyState>
    );
  }
  if (editing && canManage) {
    return <TemplateForm {...form} template={template} onDone={() => setEditing(false)} />;
  }
  return (
    <div className="space-y-4">
      <TemplateView template={template} />
      {canManage && template.status !== "ARCHIVED" && (
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" onClick={() => setEditing(true)}>
            <PencilIcon data-icon="inline-start" />
            Edit
          </Button>
          <TemplateActions organizationId={form.organizationId} template={template} />
        </div>
      )}
    </div>
  );
}

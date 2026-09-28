"use client"; // edit dialog and archive/activate for one row

import { PencilIcon, PlusIcon } from "lucide-react";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { LifecycleButton } from "@/components/patterns/lifecycle-button.client";
import { Button } from "@/components/ui/button";
import type { CategoryRow } from "../mappers";
import { useSetCategoryStatus } from "../mutations";
import { CategoryForm } from "./category-form.client";

/** *New category* — for the page header. */
export function NewCategoryButton({ organizationId }: { organizationId: string }) {
  return (
    <FormDialog
      trigger={
        <Button size="sm">
          <PlusIcon data-icon="inline-start" />
          New category
        </Button>
      }
      title="New category"
      description="Groups products, e.g. Dairy or Beverage."
    >
      {(close) => <CategoryForm organizationId={organizationId} onDone={close} />}
    </FormDialog>
  );
}

/** Edit (active records only — archived ones cannot be modified), then Archive or Activate. */
export function CategoryActions({
  organizationId,
  category,
}: {
  organizationId: string;
  category: CategoryRow;
}) {
  const status = useSetCategoryStatus(organizationId, category.id);
  const archived = category.status === "ARCHIVED";
  return (
    <div className="flex justify-end gap-1">
      {!archived && (
        <FormDialog
          trigger={
            <Button size="xs" variant="ghost" aria-label={`Edit ${category.code}`}>
              <PencilIcon data-icon="inline-start" />
              Edit
            </Button>
          }
          title={`Edit ${category.code}`}
        >
          {(close) => <CategoryForm organizationId={organizationId} category={category} onDone={close} />}
        </FormDialog>
      )}
      <LifecycleButton
        label={category.code}
        noun="category"
        size="xs"
        archived={archived}
        onArchive={() => status.mutateAsync("archive")}
        onActivate={() => status.mutateAsync("activate")}
        consequence={
          <p>
            <strong className="text-foreground">{category.name}</strong> can no longer be chosen for products.
            Products already in it keep it. You can activate it again at any time.
          </p>
        }
      />
    </div>
  );
}

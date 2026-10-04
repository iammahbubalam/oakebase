"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { WAREHOUSE_TYPES, type WarehouseRow } from "../mappers";
import { useCreateWarehouse, useUpdateWarehouse } from "../mutations";
import {
  WAREHOUSE_ERROR_FIELDS,
  WAREHOUSE_FORM_FIELDS,
  warehouseFormSchema,
  type WarehouseFormValues,
} from "../schemas";

/** Create a warehouse or edit one (W-037). The code never changes. Lives in a FormDialog. */
export function WarehouseForm({
  organizationId,
  warehouse,
  onDone,
}: {
  organizationId: string;
  warehouse?: WarehouseRow;
  onDone: () => void;
}) {
  const router = useRouter();
  const form = useForm<WarehouseFormValues>({
    resolver: zodResolver(warehouseFormSchema),
    defaultValues: {
      code: warehouse?.code ?? "",
      name: warehouse?.name ?? "",
      type: warehouse?.type ?? "MAIN",
      allowNegativeStock: warehouse?.allowNegativeStock ?? false,
    },
  });
  const allowNegative = useWatch({ control: form.control, name: "allowNegativeStock" });
  const create = useCreateWarehouse(organizationId);
  const update = useUpdateWarehouse(organizationId, warehouse ?? { id: "", version: 0 });
  const mutation = warehouse ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: WAREHOUSE_FORM_FIELDS,
    errorFields: WAREHOUSE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(warehouse ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this warehouse"
          actionLabel="Close and show the latest"
          onAction={() => {
            router.refresh();
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      <div className="grid gap-4 sm:grid-cols-[10rem_1fr]">
        {warehouse ? (
          <FixedCode code={warehouse.code} />
        ) : (
          <FormField label="Code" required error={errors.code?.message}>
            {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
          </FormField>
        )}
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} autoFocus={Boolean(warehouse)} {...form.register("name")} />}
        </FormField>
      </div>
      <FormField label="Type" required error={errors.type?.message}>
        {(field) => (
          <Select {...field} {...form.register("type")}>
            {Object.entries(WAREHOUSE_TYPES).map(([value, meta]) => (
              <option key={value} value={value}>
                {meta.label}
              </option>
            ))}
          </Select>
        )}
      </FormField>
      <CheckboxField
        label="Allow negative stock"
        hint="Lets a sale or issue go through before the goods are received here, so stock can briefly show below zero. Leave off unless this warehouse sells ahead of paperwork."
        {...form.register("allowNegativeStock")}
      />
      {allowNegative && (
        <p
          role="status"
          className="rounded-lg bg-status-warning px-3 py-2 text-xs text-status-warning-foreground"
        >
          Stock counts here can go below zero. Make sure goods are received promptly so costs stay right.
        </p>
      )}
      <FormActions
        submitLabel={warehouse ? "Save" : "Create warehouse"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

"use client"; // transfer form manages local input state, batch selection, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { PageHeader } from "@/components/patterns/page-header";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { batchesKeys } from "../../batches/keys";
import { fetchBatchesPage } from "../../batches/queries";
import type {
  ProductAdjustmentOption,
  WarehouseAdjustmentOption,
} from "../../adjustments/mappers";
import { useCreateTransfer } from "../mutations";
import {
  TRANSFER_ERROR_FIELDS,
  TRANSFER_FORM_FIELDS,
  transferFormDefaults,
  transferFormSchema,
  type TransferFormValues,
} from "../schemas";

export interface TransferFormProps {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  warehouses: WarehouseAdjustmentOption[];
  products: ProductAdjustmentOption[];
  defaultFromWarehouseId?: string;
  defaultProductId?: string;
}

export function TransferForm({
  organizationId,
  orgSlug,
  timeZone,
  warehouses,
  products,
  defaultFromWarehouseId,
  defaultProductId,
}: TransferFormProps) {
  const router = useRouter();

  const defaultToWarehouseId = warehouses.find((w) => w.id !== defaultFromWarehouseId)?.id;

  const form = useForm<TransferFormValues>({
    resolver: zodResolver(transferFormSchema),
    defaultValues: transferFormDefaults(
      timeZone,
      defaultFromWarehouseId ?? warehouses[0]?.id,
      defaultToWarehouseId ?? warehouses[1]?.id,
      defaultProductId ?? products[0]?.id,
    ),
  });

  const selectedProductId = useWatch({ control: form.control, name: "productId" });
  const selectedProduct = products.find((p) => p.id === selectedProductId);

  const { data: batchesData } = useQuery({
    queryKey: batchesKeys.list(organizationId, selectedProductId ?? "", false),
    queryFn: () => fetchBatchesPage(selectedProductId ?? "", false)(undefined, 100),
    enabled: Boolean(selectedProduct?.batchTracked),
  });

  const batches = batchesData?.items ?? [];
  const create = useCreateTransfer(organizationId, timeZone);

  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: TRANSFER_FORM_FIELDS,
    errorFields: TRANSFER_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Stock transfer recorded");
      if (selectedProductId) {
        router.push(orgPath(orgSlug, `/catalog/products/${selectedProductId}`));
      } else {
        router.push(orgPath(orgSlug, "/inventory/transfers/new"));
      }
    },
  });

  const { errors } = form.formState;

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <PageHeader
        title="New stock transfer"
        description="Move available stock from one warehouse to another in a single command."
      />

      <form onSubmit={onSubmit} noValidate className="space-y-6">
        <FormError error={formError} messages={messages} />

        <div className="grid gap-4 rounded-lg border bg-card p-6 shadow-xs">
          <h2 className="text-base font-semibold text-foreground">Transfer details</h2>

          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="Source warehouse" required error={errors.fromWarehouseId?.message}>
              {(field) => (
                <Select {...field} autoFocus {...form.register("fromWarehouseId")}>
                  {warehouses.map((w) => (
                    <option key={w.id} value={w.id}>
                      {w.name} ({w.code})
                    </option>
                  ))}
                </Select>
              )}
            </FormField>

            <FormField label="Destination warehouse" required error={errors.toWarehouseId?.message}>
              {(field) => (
                <Select {...field} {...form.register("toWarehouseId")}>
                  {warehouses.map((w) => (
                    <option key={w.id} value={w.id}>
                      {w.name} ({w.code})
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
          </div>

          <FormField label="Product" required error={errors.productId?.message}>
            {(field) => (
              <Select
                {...field}
                {...form.register("productId", {
                  onChange: () => form.setValue("batchId", ""),
                })}
              >
                {products.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name} ({p.code})
                  </option>
                ))}
              </Select>
            )}
          </FormField>

          {selectedProduct?.batchTracked && (
            <FormField label="Batch" required error={errors.batchId?.message}>
              {(field) => (
                <Select {...field} {...form.register("batchId")}>
                  <option value="">Select a batch…</option>
                  {batches.map((b) => (
                    <option key={b.id} value={b.id}>
                      {b.batchNo} {b.expiresOn ? `(Exp: ${b.expiresOn})` : ""}
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
          )}

          <div className="grid gap-4 sm:grid-cols-2">
            <FormField
              label={`Quantity (${selectedProduct?.unit ?? "units"})`}
              required
              error={errors.quantity?.message}
            >
              {(field) => (
                <Input
                  {...field}
                  type="text"
                  inputMode="decimal"
                  placeholder="e.g. 10"
                  {...form.register("quantity")}
                />
              )}
            </FormField>

            <FormField label="Date & time" error={errors.occurredAt?.message}>
              {(field) => (
                <Input {...field} type="datetime-local" {...form.register("occurredAt")} />
              )}
            </FormField>
          </div>
        </div>

        <FormActions
          submitLabel="Record transfer"
          pending={create.isPending}
          cancelHref={
            selectedProductId
              ? orgPath(orgSlug, `/catalog/products/${selectedProductId}`)
              : orgPath(orgSlug, "/catalog/products")
          }
        />
      </form>
    </div>
  );
}

"use client"; // adjustment form manages local input state, direction toggle, reason selection, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { Controller, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { PageHeader } from "@/components/patterns/page-header";
import { SearchPicker } from "@/components/patterns/search-picker.client";
import {
  productSearchKey,
  searchProducts,
  useProductRegistry,
  type ProductPick,
  type Unit,
} from "@/features/catalog";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { batchesKeys } from "../../batches/keys";
import { fetchBatchesPage } from "../../batches/queries";
import { DECREASE_REASONS, INCREASE_REASONS, REASON_LABELS } from "../mappers";
import { LocationOptions, type LocationChoice } from "@/components/patterns/location-options";
import { useCreateAdjustment } from "../mutations";
import {
  ADJUSTMENT_ERROR_FIELDS,
  ADJUSTMENT_FORM_FIELDS,
  adjustmentFormDefaults,
  adjustmentFormSchema,
  type AdjustmentFormValues,
} from "../schemas";

export interface AdjustmentFormProps {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  locations: LocationChoice[];
  /** Every unit of measure (a short list): each searched product's base unit caption. */
  units: Unit[];
  defaultLocationId?: string;
  /** The product the form starts with (`?productId=` from a product page), already read by the page. */
  defaultProduct?: ProductPick;
}

/** The place pre-selected: the first one that can be chosen (a disabled one cannot). */
function firstUsable(places: readonly LocationChoice[]): string | undefined {
  return places.find((place) => place.disabledReason === undefined)?.id;
}

export function AdjustmentForm({
  organizationId,
  orgSlug,
  timeZone,
  locations,
  units,
  defaultLocationId,
  defaultProduct,
}: AdjustmentFormProps) {
  const router = useRouter();

  const form = useForm<AdjustmentFormValues>({
    resolver: zodResolver(adjustmentFormSchema),
    defaultValues: adjustmentFormDefaults(
      timeZone,
      defaultLocationId ?? firstUsable(locations),
      defaultProduct?.id,
    ),
  });

  const direction = useWatch({ control: form.control, name: "direction" });
  const selectedProductId = useWatch({ control: form.control, name: "productId" });

  const registry = useProductRegistry(defaultProduct ? [defaultProduct] : []);
  const selectedProduct = selectedProductId ? registry.get(selectedProductId) : undefined;

  // Fetch batches if product is batch-tracked
  const { data: batchesData } = useQuery({
    queryKey: batchesKeys.options(organizationId, selectedProductId ?? ""),
    queryFn: () => fetchBatchesPage(selectedProductId ?? "", false)(undefined, 100),
    enabled: Boolean(selectedProduct?.batchTracked),
  });

  const batches = batchesData?.items ?? [];

  const create = useCreateAdjustment(organizationId, timeZone);

  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: create.mutateAsync,
    fields: ADJUSTMENT_FORM_FIELDS,
    errorFields: ADJUSTMENT_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Stock adjustment recorded");
      if (selectedProductId) {
        router.push(orgPath(orgSlug, `/catalog/products/${selectedProductId}`));
      } else {
        router.push(orgPath(orgSlug, "/inventory/stock"));
      }
    },
  });

  const { errors } = form.formState;
  const reasonOptions = direction === "INCREASE" ? INCREASE_REASONS : DECREASE_REASONS;

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <PageHeader
        title="New stock adjustment"
        description="Record inventory adjustments for recounts, wastage, opening balances, or returns."
      />

      <form onSubmit={onSubmit} noValidate className="space-y-6">
        <FormError error={formError} messages={messages} />

        <div className="grid gap-4 rounded-lg border bg-card p-6 shadow-xs">
          <h2 className="text-base font-semibold text-foreground">Adjustment details</h2>

          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="Place" required error={errors.locationId?.message}>
              {(field) => (
                <Select {...field} autoFocus {...form.register("locationId")}>
                  <LocationOptions choices={locations} />
                </Select>
              )}
            </FormField>

            <FormField label="Product" required error={errors.productId?.message}>
              {(field) => (
                <Controller
                  control={form.control}
                  name="productId"
                  render={({ field: { value, onChange, ref } }) => (
                    <SearchPicker
                      {...field}
                      ref={ref}
                      queryKey={productSearchKey(organizationId, true)}
                      search={searchProducts(organizationId, { activeOnly: true, units })}
                      selected={registry.get(value)}
                      value={value}
                      onChange={(id, product) => {
                        registry.remember(product);
                        onChange(id);
                        form.setValue("batchId", "");
                      }}
                      placeholder="Type a code or name"
                    />
                  )}
                />
              )}
            </FormField>
          </div>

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
            <FormField label="Adjustment direction" required error={errors.direction?.message}>
              {(field) => (
                <Select
                  {...field}
                  {...form.register("direction", {
                    onChange: (e) => {
                      const dir = e.target.value;
                      if (dir === "INCREASE") {
                        form.setValue("reasonCode", "OPENING_BALANCE");
                      } else {
                        form.setValue("reasonCode", "WASTAGE");
                      }
                    },
                  })}
                >
                  <option value="INCREASE">Stock in (+)</option>
                  <option value="DECREASE">Stock out (-)</option>
                </Select>
              )}
            </FormField>

            <FormField label="Reason" required error={errors.reasonCode?.message}>
              {(field) => (
                <Select {...field} {...form.register("reasonCode")}>
                  {reasonOptions.map((code) => (
                    <option key={code} value={code}>
                      {REASON_LABELS[code]}
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
          </div>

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

            {direction === "INCREASE" ? (
              <FormField label="Unit cost" error={errors.unitCost?.message}>
                {(field) => (
                  <Input
                    {...field}
                    type="text"
                    inputMode="decimal"
                    placeholder="e.g. 125.00"
                    {...form.register("unitCost")}
                  />
                )}
              </FormField>
            ) : (
              <div />
            )}
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="Date & time" error={errors.occurredAt?.message}>
              {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
            </FormField>

            <FormField label="Reason detail / notes" error={errors.reasonDetail?.message}>
              {(field) => (
                <Textarea
                  {...field}
                  rows={2}
                  placeholder="Additional context or count notes…"
                  {...form.register("reasonDetail")}
                />
              )}
            </FormField>
          </div>
        </div>

        <FormActions
          submitLabel="Record adjustment"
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

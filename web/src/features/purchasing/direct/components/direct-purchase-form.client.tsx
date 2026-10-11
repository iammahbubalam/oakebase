"use client"; // form state, live totals and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { PlusIcon, Trash2Icon } from "lucide-react";
import { useRouter } from "next/navigation";
import { Controller, useFieldArray, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { ProductUnitSelect, type Unit } from "@/features/catalog";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { MoneyText } from "@/components/patterns/money-text";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { useCreateDirectPurchase } from "../mutations";
import {
  DIRECT_PURCHASE_ERROR_FIELDS,
  DIRECT_PURCHASE_FORM_FIELDS,
  EMPTY_DIRECT_LINE,
  directPurchaseFormDefaults,
  directPurchaseFormSchema,
  directPurchaseFormTotal,
  directPurchaseLineAmount,
  type DirectPurchaseFormValues,
} from "../schemas";

export interface DirectPurchaseFormProps {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  branches: { id: string; name: string }[];
  /** Only the warehouses this user may buy into. */
  warehouses: { id: string; name: string }[];
  suppliers: { id: string; name: string }[];
  products: {
    id: string;
    code: string;
    name: string;
    unit: string;
    baseUomId: string;
    batchTracked: boolean;
  }[];
  /** Every unit of measure, so a line can offer the product's other units (cases, boxes…). */
  units: Unit[];
  defaultBranchId?: string;
  defaultWarehouseId?: string;
  defaultSupplierId?: string;
}

/**
 * Record goods bought and received at once, without a purchase order. Same shape as the purchase order form:
 * type-ahead supplier and products, exact live line and purchase totals, the organization's clock for the date.
 * Batch details appear only on rows whose product is batch-tracked. Saving opens the recorded purchase.
 */
export function DirectPurchaseForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  branches,
  warehouses,
  suppliers,
  products,
  units,
  defaultBranchId,
  defaultWarehouseId,
  defaultSupplierId,
}: DirectPurchaseFormProps) {
  const router = useRouter();
  const form = useForm<DirectPurchaseFormValues>({
    resolver: zodResolver(directPurchaseFormSchema),
    defaultValues: directPurchaseFormDefaults(
      {
        branchId: defaultBranchId ?? (branches.length === 1 ? (branches[0]?.id ?? "") : ""),
        warehouseId: defaultWarehouseId ?? (warehouses.length === 1 ? (warehouses[0]?.id ?? "") : ""),
        supplierId: defaultSupplierId,
      },
      timeZone,
    ),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const lines = useWatch({ control: form.control, name: "lines" });
  const productById = (id: string) => products.find((p) => p.id === id);
  const create = useCreateDirectPurchase(organizationId, timeZone, {
    uomOf: (id) => productById(id)?.baseUomId ?? "",
    isBatchTracked: (id) => productById(id)?.batchTracked ?? false,
  });
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: DIRECT_PURCHASE_FORM_FIELDS,
    errorFields: DIRECT_PURCHASE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Direct purchase recorded");
      router.push(orgPath(orgSlug, `/purchasing/direct/${saved.id}`));
    },
  });
  const { errors } = form.formState;

  const supplierOptions: PickerOption[] = suppliers.map((s) => ({ id: s.id, label: s.name }));
  const productOptions: PickerOption[] = products.map((p) => ({
    id: p.id,
    label: `${p.code} — ${p.name}`,
    keys: [p.code],
  }));
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="dp-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <h2 id="dp-details" className="text-base font-semibold sm:col-span-2">
          Purchase details
        </h2>
        <FormField label="Supplier" required error={errors.supplierId?.message}>
          {(field) => (
            <Controller
              control={form.control}
              name="supplierId"
              render={({ field: { value, onChange, ref } }) => (
                <OptionPicker
                  {...field}
                  ref={ref}
                  options={supplierOptions}
                  value={value}
                  onChange={onChange}
                  placeholder="Type a supplier name"
                />
              )}
            />
          )}
        </FormField>
        <FormField label="Purchase date and time" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField label="Branch" required error={errors.branchId?.message}>
          {(field) => (
            <Select {...field} {...form.register("branchId")}>
              {branches.length !== 1 && <option value="">Choose a branch…</option>}
              {branches.map((branch) => (
                <option key={branch.id} value={branch.id}>
                  {branch.name}
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField label="Receiving warehouse" required error={errors.warehouseId?.message}>
          {(field) => (
            <Select {...field} {...form.register("warehouseId")}>
              {warehouses.length !== 1 && <option value="">Choose a warehouse…</option>}
              {warehouses.map((warehouse) => (
                <option key={warehouse.id} value={warehouse.id}>
                  {warehouse.name}
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField
          label="Memo"
          description="Optional. A vendor reference or a note."
          error={errors.memo?.message}
          className="grid gap-1.5 sm:col-span-2"
        >
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="dp-lines" className="rounded-lg border bg-card p-4">
        <h2 id="dp-lines" className="mb-3 text-base font-semibold">
          Products bought
        </h2>
        <div
          aria-hidden
          className="mb-1 hidden gap-3 px-1 text-xs font-medium text-muted-foreground md:grid md:grid-cols-[minmax(0,3fr)_7rem_8rem_8rem_2.25rem]"
        >
          <span>Product</span>
          <span>Quantity</span>
          <span>Unit cost</span>
          <span className="text-right">Line total</span>
          <span />
        </div>

        <ul className="grid gap-3">
          {fields.map((row, index) => {
            const line = lines?.[index];
            const product = line?.productId ? productById(line.productId) : undefined;
            const amount = line ? directPurchaseLineAmount(line) : null;
            const rowErrors = errors.lines?.[index];
            return (
              <li key={row.id}>
                <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_7rem_8rem_8rem_2.25rem] md:items-start md:border-0 md:p-0">
                  <legend className="sr-only">Line {index + 1}</legend>
                  <FormField
                    label="Product"
                    labelClassName="md:sr-only"
                    error={rowErrors?.productId?.message}
                  >
                    {(field) => (
                      <Controller
                        control={form.control}
                        name={`lines.${index}.productId`}
                        render={({ field: { value, onChange, ref } }) => (
                          <OptionPicker
                            {...field}
                            ref={ref}
                            options={productOptions}
                            value={value}
                            onChange={(id) => {
                              onChange(id);
                              // A new product starts in its base unit.
                              form.setValue(`lines.${index}.uomId`, "");
                            }}
                            placeholder="Type a code or name"
                          />
                        )}
                      />
                    )}
                  </FormField>
                  <FormField
                    label="Quantity"
                    labelClassName="md:sr-only"
                    error={rowErrors?.quantity?.message}
                  >
                    {(field) => (
                      <>
                        <Input
                          {...field}
                          inputMode="decimal"
                          className="text-right"
                          {...form.register(`lines.${index}.quantity`)}
                        />
                        {product && (
                          <ProductUnitSelect
                            organizationId={organizationId}
                            productId={product.id}
                            baseUomId={product.baseUomId}
                            units={units}
                            value={line?.uomId ?? ""}
                            aria-label={`Unit of line ${index + 1}`}
                            onChange={(uomId) => form.setValue(`lines.${index}.uomId`, uomId)}
                          />
                        )}
                      </>
                    )}
                  </FormField>
                  <FormField
                    label="Unit cost"
                    labelClassName="md:sr-only"
                    error={rowErrors?.unitCost?.message}
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.unitCost`)}
                      />
                    )}
                  </FormField>
                  <div className="flex items-center justify-between gap-2 md:justify-end md:pt-1.5">
                    <span className="text-sm text-muted-foreground md:sr-only">Line total</span>
                    <span className="text-sm font-medium">
                      {amount ? <MoneyText amount={amount} currency={currency} /> : "—"}
                    </span>
                  </div>
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-sm"
                    aria-label={`Remove line ${index + 1}`}
                    disabled={fields.length === 1}
                    onClick={() => remove(index)}
                  >
                    <Trash2Icon />
                  </Button>

                  {product?.batchTracked && (
                    <div className="grid gap-3 rounded-sm bg-muted/40 p-3 sm:grid-cols-3 md:col-span-full">
                      <FormField
                        label="Batch number"
                        description="Leave empty for an automatic LOT-<date>."
                        error={rowErrors?.batchNo?.message}
                      >
                        {(field) => <Input {...field} {...form.register(`lines.${index}.batchNo`)} />}
                      </FormField>
                      <FormField label="Manufactured on" error={rowErrors?.manufacturedOn?.message}>
                        {(field) => (
                          <Input {...field} type="date" {...form.register(`lines.${index}.manufacturedOn`)} />
                        )}
                      </FormField>
                      <FormField label="Expires on" error={rowErrors?.expiresOn?.message}>
                        {(field) => (
                          <Input {...field} type="date" {...form.register(`lines.${index}.expiresOn`)} />
                        )}
                      </FormField>
                    </div>
                  )}
                </fieldset>
              </li>
            );
          })}
        </ul>

        {linesError && (
          <p role="alert" className="mt-2 text-xs text-destructive">
            {linesError}
          </p>
        )}

        <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() =>
              append(
                { ...EMPTY_DIRECT_LINE },
                { shouldFocus: true, focusName: `lines.${fields.length}.productId` },
              )
            }
          >
            <PlusIcon data-icon="inline-start" />
            Add product
          </Button>
          <p className="text-sm">
            <span className="text-muted-foreground">Purchase total </span>
            <strong className="text-base">
              <MoneyText amount={directPurchaseFormTotal(lines ?? [])} currency={currency} />
            </strong>
          </p>
        </div>
      </section>

      <FormActions
        align="start"
        submitLabel="Record direct purchase"
        pending={create.isPending}
        cancelHref={orgPath(orgSlug, "/purchasing/direct")}
      />
    </form>
  );
}

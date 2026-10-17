"use client"; // form state, live totals and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { PlusIcon, Trash2Icon } from "lucide-react";
import { useRouter } from "next/navigation";
import { Controller, useFieldArray, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import {
  ProductUnitSelect,
  productSearchKey,
  searchProducts,
  useProductRegistry,
  type Unit,
} from "@/features/catalog";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { MoneyText } from "@/components/patterns/money-text";
import type { PickerOption } from "@/components/patterns/option-picker.client";
import { SearchPicker } from "@/components/patterns/search-picker.client";
import { searchSuppliers, supplierSearchKey } from "@/features/supplier";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { useCreatePurchaseOrder } from "../mutations";
import {
  EMPTY_PO_LINE,
  PO_ERROR_FIELDS,
  PO_FORM_FIELDS,
  poFormDefaults,
  purchaseOrderFormSchema,
  purchaseOrderFormTotal,
  purchaseOrderLineAmount,
  type PurchaseOrderFormValues,
} from "../schemas";

export type PurchaseOrderFormProps = {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  /** Every unit of measure, so a line can offer the product's other units (cases, boxes…). */
  units: Unit[];
  /** The supplier the document starts with (`?supplierId=` from a supplier page), already read by the page. */
  defaultSupplier?: PickerOption;
};

/**
 * Create a purchase order (a DRAFT). Built for fast keyboard entry: pick the supplier by typing, add
 * lines by typing a product code, see exact line and order totals as you go. Saving opens the order,
 * where the next step (Approve, then Receive goods) is the primary button.
 */
export function PurchaseOrderForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  units,
  defaultSupplier,
}: PurchaseOrderFormProps) {
  const router = useRouter();
  const form = useForm<PurchaseOrderFormValues>({
    resolver: zodResolver(purchaseOrderFormSchema),
    defaultValues: poFormDefaults(timeZone, defaultSupplier?.id),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const lines = useWatch({ control: form.control, name: "lines" });
  const registry = useProductRegistry();
  const create = useCreatePurchaseOrder(
    organizationId,
    timeZone,
    (productId) => registry.get(productId)?.baseUomId ?? "",
  );
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: create.mutateAsync,
    fields: PO_FORM_FIELDS,
    errorFields: PO_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Draft saved — approve it to start receiving goods");
      router.push(orgPath(orgSlug, `/purchasing/orders/${saved.id}`));
    },
  });
  const { errors } = form.formState;

  const searchActiveProducts = searchProducts(organizationId, { activeOnly: true, units });
  const productById = registry.get;
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="po-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <h2 id="po-details" className="text-base font-semibold sm:col-span-2">
          Order details
        </h2>
        <FormField label="Supplier" required error={errors.supplierId?.message}>
          {(field) => (
            <Controller
              control={form.control}
              name="supplierId"
              render={({ field: { value, onChange, ref } }) => (
                <SearchPicker
                  {...field}
                  ref={ref}
                  queryKey={supplierSearchKey(organizationId, true)}
                  search={searchSuppliers(organizationId, { activeOnly: true })}
                  selected={defaultSupplier}
                  value={value}
                  onChange={onChange}
                  placeholder="Type a supplier name or code"
                />
              )}
            />
          )}
        </FormField>
        <FormField label="Order date and time" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField label="Memo" description="Optional. For your own reference." error={errors.memo?.message}>
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="po-lines" className="rounded-lg border bg-card p-4">
        <h2 id="po-lines" className="mb-3 text-base font-semibold">
          Products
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
            const amount = line ? purchaseOrderLineAmount(line) : null;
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
                          <SearchPicker
                            {...field}
                            ref={ref}
                            queryKey={productSearchKey(organizationId, true)}
                            search={searchActiveProducts}
                            selected={registry.get(value)}
                            value={value}
                            onChange={(id, product) => {
                              registry.remember(product);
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
                        {line?.productId && productById(line.productId) && (
                          <ProductUnitSelect
                            organizationId={organizationId}
                            productId={line.productId}
                            baseUomId={productById(line.productId)!.baseUomId}
                            units={units}
                            value={line.uomId}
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
                { ...EMPTY_PO_LINE },
                { shouldFocus: true, focusName: `lines.${fields.length}.productId` },
              )
            }
          >
            <PlusIcon data-icon="inline-start" />
            Add product
          </Button>
          <p className="text-sm">
            <span className="text-muted-foreground">Order total </span>
            <strong className="text-base">
              <MoneyText amount={purchaseOrderFormTotal(lines ?? [])} currency={currency} />
            </strong>
          </p>
        </div>
      </section>

      <FormActions
        align="start"
        submitLabel="Save draft"
        pending={create.isPending}
        cancelHref={orgPath(orgSlug, "/purchasing/orders")}
      />
    </form>
  );
}

"use client"; // form state, price suggestions, live totals and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { PlusIcon, Trash2Icon } from "lucide-react";
import { useRouter } from "next/navigation";
import { Controller, useFieldArray, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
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
import { trimDecimal } from "@/domain/decimal";
import { orgPath } from "@/lib/url/org-path";
import { useCreateSalesOrder } from "../mutations";
import { fetchPriceSuggestion } from "../queries";
import {
  EMPTY_SALES_LINE,
  SALES_ORDER_ERROR_FIELDS,
  SALES_ORDER_FORM_FIELDS,
  salesOrderFormDefaults,
  salesOrderFormSchema,
  salesOrderFormTotal,
  salesOrderLineAmount,
  toCreateSalesOrderRequest,
  type SalesOrderFormValues,
} from "../schemas";

type Product = { id: string; code: string; name: string; unit: string; baseUomId: string };

const SOURCE_TEXT = { CUSTOMER: "Customer price", CATALOG: "List price" } as const;

/**
 * Create a sales order (a DRAFT). Pick the customer by typing a name, code or phone number, add products
 * by typing a code: each line's price is filled in from the customer's own price, else the list price —
 * and a price you type is never overwritten. Exact line and order totals as you go. Saving opens the
 * order, where *Confirm order* checks credit and reserves stock.
 */
export function SalesOrderForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  customers,
  branches,
  warehouses,
  products,
  defaultCustomerId,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  customers: { id: string; code: string; name: string; phone: string | null }[];
  branches: { id: string; name: string }[];
  warehouses: { id: string; code: string; name: string }[];
  products: Product[];
  defaultCustomerId?: string;
}) {
  const router = useRouter();
  const form = useForm<SalesOrderFormValues>({
    resolver: zodResolver(salesOrderFormSchema),
    defaultValues: salesOrderFormDefaults(
      {
        branchId: branches.length === 1 ? (branches[0]?.id ?? "") : "",
        warehouseId: warehouses.length === 1 ? (warehouses[0]?.id ?? "") : "",
        customerId: defaultCustomerId,
      },
      timeZone,
    ),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const lines = useWatch({ control: form.control, name: "lines" });
  const create = useCreateSalesOrder(organizationId);
  const productById = (id: string) => products.find((p) => p.id === id);
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: (values) =>
      create.mutateAsync(
        toCreateSalesOrderRequest(values, organizationId, timeZone, (id) => productById(id)?.baseUomId ?? ""),
      ),
    fields: SALES_ORDER_FORM_FIELDS,
    errorFields: SALES_ORDER_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Draft saved — confirm it to reserve the stock");
      router.push(orgPath(orgSlug, `/sales/orders/${saved.id}`));
    },
  });
  const { errors } = form.formState;

  /** Ask for the price of one row (event-driven, not an effect) and fill it unless the user typed one. */
  async function suggestPrice(index: number, customerId: string, productId: string) {
    const product = productById(productId);
    if (!customerId || !product) return;
    const suggestion = await fetchPriceSuggestion(
      organizationId,
      customerId,
      productId,
      product.baseUomId,
    ).catch(() => null);
    const current = form.getValues(`lines.${index}`);
    // The row or the customer may have changed while we waited: an answer for the previous customer or product is
    // stale and must not fill anything (audit 2026-10-11 M-4). RHF marks every appended row dirty, so "typed by hand"
    // is tracked explicitly in `priceSource`.
    if (current?.productId !== productId || form.getValues("customerId") !== customerId) return;
    if (current.priceSource === "TYPED") return;
    if (suggestion) {
      form.setValue(`lines.${index}.unitPrice`, trimDecimal(suggestion.unitPrice));
    } else if (current.priceSource === "CUSTOMER" || current.priceSource === "CATALOG") {
      // The earlier suggestion no longer applies and nothing replaces it: do not leave a price nobody chose.
      form.setValue(`lines.${index}.unitPrice`, "");
    }
    form.setValue(`lines.${index}.priceSource`, suggestion?.source ?? "NONE");
  }

  const customerOptions: PickerOption[] = customers.map((c) => ({
    id: c.id,
    label: `${c.name} (${c.code})`,
    keys: [c.code, ...(c.phone ? [c.phone] : [])],
  }));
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
        aria-labelledby="so-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <h2 id="so-details" className="text-base font-semibold sm:col-span-2">
          Order details
        </h2>
        <FormField
          label="Customer"
          required
          description="Type a name, a code or a phone number."
          error={errors.customerId?.message}
        >
          {(field) => (
            <Controller
              control={form.control}
              name="customerId"
              render={({ field: { value, onChange, ref } }) => (
                <OptionPicker
                  {...field}
                  ref={ref}
                  options={customerOptions}
                  value={value}
                  onChange={(id) => {
                    onChange(id);
                    // A different customer may have different prices: refresh the rows not typed by hand.
                    fields.forEach((row, index) => {
                      const productId = form.getValues(`lines.${index}.productId`);
                      if (productId && id) void suggestPrice(index, id, productId);
                    });
                  }}
                  placeholder="Type to search customers"
                />
              )}
            />
          )}
        </FormField>
        <FormField label="Sold from warehouse" required error={errors.warehouseId?.message}>
          {(field) => (
            <Select {...field} {...form.register("warehouseId")}>
              {warehouses.length !== 1 && <option value="">Choose a warehouse…</option>}
              {warehouses.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name} ({w.code})
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField label="Branch" required error={errors.branchId?.message}>
          {(field) => (
            <Select {...field} {...form.register("branchId")}>
              {branches.length !== 1 && <option value="">Choose a branch…</option>}
              {branches.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.name}
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField label="Order date and time" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField
          label="Memo"
          description="Optional."
          error={errors.memo?.message}
          className="grid gap-1.5 sm:col-span-2"
        >
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="so-lines" className="rounded-lg border bg-card p-4">
        <h2 id="so-lines" className="mb-3 text-base font-semibold">
          Products
        </h2>
        <div
          aria-hidden
          className="mb-1 hidden gap-3 px-1 text-xs font-medium text-muted-foreground md:grid md:grid-cols-[minmax(0,3fr)_7rem_8rem_8rem_2.25rem]"
        >
          <span>Product</span>
          <span>Quantity</span>
          <span>Unit price</span>
          <span className="text-right">Line total</span>
          <span />
        </div>

        <ul className="grid gap-3">
          {fields.map((row, index) => {
            const line = lines?.[index];
            const amount = line ? salesOrderLineAmount(line) : null;
            const rowErrors = errors.lines?.[index];
            const source = line?.priceSource;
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
                              if (id) void suggestPrice(index, form.getValues("customerId"), id);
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
                    description={line?.productId ? productById(line.productId)?.unit : undefined}
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.quantity`)}
                      />
                    )}
                  </FormField>
                  <FormField
                    label="Unit price"
                    labelClassName="md:sr-only"
                    error={rowErrors?.unitPrice?.message}
                    description={
                      source === "NONE"
                        ? "No price set — enter one"
                        : source === "CUSTOMER" || source === "CATALOG"
                          ? SOURCE_TEXT[source]
                          : !form.getValues("customerId") && line?.productId
                            ? "Choose the customer to see the price"
                            : undefined
                    }
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.unitPrice`, {
                          // A price typed by hand is the user's: the "Customer price" note no longer applies.
                          onChange: () => form.setValue(`lines.${index}.priceSource`, "TYPED"),
                        })}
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
                { ...EMPTY_SALES_LINE },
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
              <MoneyText amount={salesOrderFormTotal(lines ?? [])} currency={currency} />
            </strong>
          </p>
        </div>
      </section>

      <FormActions
        align="start"
        submitLabel="Save draft"
        pending={create.isPending}
        cancelHref={orgPath(orgSlug, "/sales/orders")}
      />
    </form>
  );
}

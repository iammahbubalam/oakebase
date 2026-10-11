"use client"; // form state, price lookups, live totals and submit

import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useState } from "react";
import { Controller, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { MoneyText } from "@/components/patterns/money-text";
import type { Unit } from "@/features/catalog";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { trimDecimal } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import { orgPath } from "@/lib/url/org-path";
import { SalesLinesEditor } from "../../orders/components/sales-lines-editor.client";
import { fetchPriceSuggestion } from "../../orders/queries";
import { salesInvoiceTotal } from "../../invoices/mappers";
import { salesOrderFormTotal } from "../../orders/schemas";
import { useQuickSale } from "../mutations";
import { fetchListPrice } from "../queries";
import {
  CUSTOMER_MODES,
  PAYMENT_METHODS,
  PAY_MODES,
  PAY_MODE_LABELS,
  PRICE_CATEGORIES,
  QUICK_SALE_ERROR_FIELDS,
  QUICK_SALE_FORM_FIELDS,
  amountPaidNow,
  quickSaleFormDefaults,
  quickSaleFormSchema,
  type QuickSaleFormValues,
} from "../schemas";

type QuickSaleResponse = components["schemas"]["QuickSaleResponse"];
type Product = { id: string; code: string; name: string; unit: string; baseUomId: string };

const METHOD_LABELS = {
  CASH: "Cash",
  BANK_TRANSFER: "Bank transfer",
  MOBILE_BANKING: "Mobile banking",
  CHEQUE: "Cheque",
} as const;
const CATEGORY_LABELS = { RETAIL: "Retail", KHUCHRA: "Khuchra", BULK: "Bulk" } as const;

/**
 * Sell at the counter in one step: order, delivery and invoice — and the receipt when the customer pays now — are
 * created together or not at all. The buyer is an existing customer (found by name, code or phone) or a new one.
 * Prices come from the customer's own price, else the list price; a price you type is never overwritten.
 * Pressing *Record sale* twice records one sale.
 */
export function QuickSaleForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  customers,
  branches,
  warehouses,
  products,
  units,
  canTakePayment,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  customers: { id: string; code: string; name: string; phone: string | null }[];
  branches: { id: string; name: string }[];
  /** Only the warehouses this user may sell from. */
  warehouses: { id: string; code: string; name: string }[];
  products: Product[];
  units: Unit[];
  /** The user holds `SALES.RECEIVE`: without it every sale is on account. */
  canTakePayment: boolean;
}) {
  const defaults = () =>
    quickSaleFormDefaults(
      {
        branchId: branches.length === 1 ? (branches[0]?.id ?? "") : "",
        warehouseId: warehouses.length === 1 ? (warehouses[0]?.id ?? "") : "",
      },
      timeZone,
    );
  const form = useForm<QuickSaleFormValues>({
    resolver: zodResolver(quickSaleFormSchema),
    defaultValues: { ...defaults(), payMode: canTakePayment ? "FULL" : "NONE" },
  });
  const [done, setDone] = useState<QuickSaleResponse | null>(null);
  const productById = (id: string) => products.find((p) => p.id === id);
  const sale = useQuickSale(organizationId, timeZone, (id) => productById(id)?.baseUomId ?? "");
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: sale.mutateAsync,
    fields: QUICK_SALE_FORM_FIELDS,
    errorFields: QUICK_SALE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Sale recorded");
      setDone(saved);
    },
  });
  const { errors } = form.formState;
  const mode = useWatch({ control: form.control, name: "customerMode" });
  const payMode = useWatch({ control: form.control, name: "payMode" });
  const lines = useWatch({ control: form.control, name: "lines" });
  const typedAmount = useWatch({ control: form.control, name: "amountPaidNow" });
  const total = salesOrderFormTotal(lines ?? []);

  /** Ask for the price of one row and fill it unless the user typed one or the answer is for a buyer/product no longer chosen. */
  async function priceRow(index: number, productId: string) {
    const product = productById(productId);
    if (!product) return;
    const uomId = form.getValues(`lines.${index}.uomId`) || product.baseUomId;
    const asked = { mode: form.getValues("customerMode"), customerId: form.getValues("customerId") };
    if (asked.mode === "EXISTING" && !asked.customerId) return;
    // The list price is per base unit: for another unit a new customer's price is typed (nothing to suggest).
    const found =
      asked.mode === "NEW" && uomId !== product.baseUomId
        ? null
        : asked.mode === "NEW"
          ? await fetchListPrice(organizationId, productId)
              .then((price) => (price ? ({ unitPrice: price, source: "CATALOG" } as const) : null))
              .catch(() => null)
          : await fetchPriceSuggestion(organizationId, asked.customerId, productId, uomId).catch(() => null);
    const current = form.getValues(`lines.${index}`);
    if (
      current?.productId !== productId ||
      (current.uomId || product.baseUomId) !== uomId ||
      form.getValues("customerMode") !== asked.mode ||
      form.getValues("customerId") !== asked.customerId ||
      current.priceSource === "TYPED"
    ) {
      return;
    }
    if (found) {
      form.setValue(`lines.${index}.unitPrice`, trimDecimal(found.unitPrice));
    } else if (current.priceSource === "CUSTOMER" || current.priceSource === "CATALOG") {
      form.setValue(`lines.${index}.unitPrice`, "");
    }
    form.setValue(`lines.${index}.priceSource`, found?.source ?? "NONE");
  }

  /** The buyer changed: every row not typed by hand asks again. */
  function repriceAll() {
    form.getValues("lines").forEach((row, index) => {
      if (row.productId) void priceRow(index, row.productId);
    });
  }

  const customerOptions: PickerOption[] = customers.map((c) => ({
    id: c.id,
    label: `${c.name} (${c.code})`,
    keys: [c.code, ...(c.phone ? [c.phone] : [])],
  }));

  if (done) {
    return (
      <section aria-labelledby="qs-done" className="grid max-w-3xl gap-4 rounded-lg border bg-card p-6">
        <h2 id="qs-done" className="text-lg font-semibold">
          Sale recorded
        </h2>
        <p className="text-sm text-muted-foreground">
          {done.order.customerName}:{" "}
          <MoneyText amount={salesInvoiceTotal(done.invoice.lines)} currency={currency} />
          {done.receipt ? (
            <>
              {" "}
              — paid <MoneyText amount={done.receipt.amount} currency={currency} />
            </>
          ) : (
            " — on account"
          )}
          .
        </p>
        <ul className="grid gap-1 text-sm">
          <li>
            Order{" "}
            <Link className="underline" href={orgPath(orgSlug, `/sales/orders/${done.order.id}`)}>
              {done.order.orderNo}
            </Link>
          </li>
          <li>
            Delivery{" "}
            <Link className="underline" href={orgPath(orgSlug, `/sales/deliveries/${done.delivery.id}`)}>
              {done.delivery.deliveryNo}
            </Link>
          </li>
          <li>
            Invoice{" "}
            <Link className="underline" href={orgPath(orgSlug, `/sales/invoices/${done.invoice.id}`)}>
              {done.invoice.invoiceNo}
            </Link>
          </li>
          {done.receipt && (
            <li>
              Receipt{" "}
              <Link className="underline" href={orgPath(orgSlug, `/sales/receipts/${done.receipt.id}`)}>
                {done.receipt.receiptNo}
              </Link>
            </li>
          )}
        </ul>
        <div>
          <Button
            type="button"
            onClick={() => {
              form.reset({ ...defaults(), payMode: canTakePayment ? "FULL" : "NONE" });
              setDone(null);
            }}
          >
            New sale
          </Button>
        </div>
      </section>
    );
  }

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="qs-customer"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <h2 id="qs-customer" className="text-base font-semibold sm:col-span-2">
          Customer
        </h2>
        <fieldset className="flex flex-wrap gap-4 sm:col-span-2">
          <legend className="sr-only">Who is buying</legend>
          {CUSTOMER_MODES.map((value) => (
            <label key={value} className="flex items-center gap-2 text-sm">
              <input
                type="radio"
                value={value}
                {...form.register("customerMode", { onChange: () => repriceAll() })}
              />
              {value === "EXISTING" ? "Existing customer" : "New customer"}
            </label>
          ))}
        </fieldset>
        {mode === "EXISTING" ? (
          <FormField
            label="Customer"
            required
            description="Type a name, a code or a phone number."
            error={errors.customerId?.message}
            className="grid gap-1.5 sm:col-span-2"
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
                      if (id) repriceAll();
                    }}
                    placeholder="Type to search customers"
                  />
                )}
              />
            )}
          </FormField>
        ) : (
          <>
            <FormField label="Name" required error={errors.newName?.message}>
              {(field) => <Input {...field} autoComplete="off" {...form.register("newName")} />}
            </FormField>
            <FormField label="Phone" required error={errors.newPhone?.message}>
              {(field) => <Input {...field} type="tel" autoComplete="off" {...form.register("newPhone")} />}
            </FormField>
            <FormField label="Price category">
              {(field) => (
                <Select {...field} {...form.register("newPriceCategory")}>
                  {PRICE_CATEGORIES.map((c) => (
                    <option key={c} value={c}>
                      {CATEGORY_LABELS[c]}
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
          </>
        )}
      </section>

      <section
        aria-labelledby="qs-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-3"
      >
        <h2 id="qs-details" className="text-base font-semibold sm:col-span-3">
          Sale details
        </h2>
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
        <FormField label="Sale date and time" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField
          label="Memo"
          description="Optional."
          error={errors.memo?.message}
          className="grid gap-1.5 sm:col-span-3"
        >
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <SalesLinesEditor
        form={form}
        organizationId={organizationId}
        units={units}
        products={products}
        currency={currency}
        headingId="qs-lines"
        totalLabel="Sale total"
        onProductChosen={(index, productId) => void priceRow(index, productId)}
        onUnitChosen={(index, productId) => void priceRow(index, productId)}
        missingPriceHint={() =>
          mode === "EXISTING" && !form.getValues("customerId")
            ? "Choose the customer to see the price"
            : undefined
        }
      />

      <section aria-labelledby="qs-pay" className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-3">
        <h2 id="qs-pay" className="text-base font-semibold sm:col-span-3">
          Payment
        </h2>
        <fieldset className="flex flex-wrap gap-4 sm:col-span-3">
          <legend className="sr-only">How much is paid now</legend>
          {PAY_MODES.filter((m) => canTakePayment || m === "NONE").map((value) => (
            <label key={value} className="flex items-center gap-2 text-sm">
              <input type="radio" value={value} {...form.register("payMode")} />
              {PAY_MODE_LABELS[value]}
            </label>
          ))}
        </fieldset>
        {!canTakePayment && (
          <p className="text-xs text-muted-foreground sm:col-span-3">
            You may record the sale but not take payment; the customer will owe the invoice.
          </p>
        )}
        {payMode === "PART" && (
          <FormField label="Amount paid now" required error={errors.amountPaidNow?.message}>
            {(field) => (
              <Input
                {...field}
                inputMode="decimal"
                className="text-right"
                {...form.register("amountPaidNow")}
              />
            )}
          </FormField>
        )}
        {payMode !== "NONE" && (
          <>
            <FormField label="Paid by" error={errors.paymentMethod?.message}>
              {(field) => (
                <Select {...field} {...form.register("paymentMethod")}>
                  {PAYMENT_METHODS.map((m) => (
                    <option key={m} value={m}>
                      {METHOD_LABELS[m]}
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
            <FormField
              label="Reference"
              description="Optional: a transaction or cheque number."
              error={errors.reference?.message}
            >
              {(field) => <Input {...field} {...form.register("reference")} />}
            </FormField>
          </>
        )}
        <p className="text-sm sm:col-span-3">
          <span className="text-muted-foreground">Paid now </span>
          <strong>
            <MoneyText
              amount={amountPaidNow(payMode, typedAmount, lines ?? []) ?? "0.0000"}
              currency={currency}
            />
          </strong>
          <span className="text-muted-foreground"> of </span>
          <MoneyText amount={total} currency={currency} />
        </p>
      </section>

      <div className="flex gap-3">
        <Button type="submit" disabled={sale.isPending}>
          {sale.isPending ? "Recording…" : "Record sale"}
        </Button>
      </div>
    </form>
  );
}

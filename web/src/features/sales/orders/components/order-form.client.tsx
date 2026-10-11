"use client"; // form state, price suggestions, live totals and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { Controller, useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import type { Unit } from "@/features/catalog";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { trimDecimal } from "@/domain/decimal";
import { orgPath } from "@/lib/url/org-path";
import { useCreateSalesOrder } from "../mutations";
import { SalesLinesEditor } from "./sales-lines-editor.client";
import { fetchPriceSuggestion } from "../queries";
import {
  SALES_ORDER_ERROR_FIELDS,
  SALES_ORDER_FORM_FIELDS,
  salesOrderFormDefaults,
  salesOrderFormSchema,
  toCreateSalesOrderRequest,
  type SalesOrderFormValues,
} from "../schemas";

type Product = { id: string; code: string; name: string; unit: string; baseUomId: string };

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
  units,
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
  units: Unit[];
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
    const uomId = form.getValues(`lines.${index}.uomId`) || product.baseUomId;
    const suggestion = await fetchPriceSuggestion(organizationId, customerId, productId, uomId).catch(
      () => null,
    );
    const current = form.getValues(`lines.${index}`);
    // The row or the customer may have changed while we waited: an answer for the previous customer or product is
    // stale and must not fill anything (audit 2026-10-11 M-4). RHF marks every appended row dirty, so "typed by hand"
    // is tracked explicitly in `priceSource`.
    if (
      current?.productId !== productId ||
      (current.uomId || product.baseUomId) !== uomId ||
      form.getValues("customerId") !== customerId
    ) {
      return;
    }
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
                    form.getValues("lines").forEach((row, index) => {
                      if (row.productId && id) void suggestPrice(index, id, row.productId);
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

      <SalesLinesEditor
        form={form}
        organizationId={organizationId}
        units={units}
        products={products}
        currency={currency}
        headingId="so-lines"
        totalLabel="Order total"
        onProductChosen={(index, productId) =>
          void suggestPrice(index, form.getValues("customerId"), productId)
        }
        onUnitChosen={(index, productId) => void suggestPrice(index, form.getValues("customerId"), productId)}
        missingPriceHint={() =>
          form.getValues("customerId") ? undefined : "Choose the customer to see the price"
        }
      />

      <FormActions
        align="start"
        submitLabel="Save draft"
        pending={create.isPending}
        cancelHref={orgPath(orgSlug, "/sales/orders")}
      />
    </form>
  );
}

"use client"; // form state and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { Controller, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { SearchPicker } from "@/components/patterns/search-picker.client";
import { productSearchKey, searchProducts, useProductRegistry, type Unit } from "@/features/catalog";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { useSetCustomerPrice } from "../mutations";
import {
  CUSTOMER_PRICE_ERROR_FIELDS,
  CUSTOMER_PRICE_FORM_FIELDS,
  customerPriceFormDefaults,
  customerPriceFormSchema,
  type CustomerPriceFormValues,
} from "../schemas";

/**
 * Give this customer their own price for a product from a moment (default: now, in the organization's clock).
 * The price is per the product's base unit. Prices are never edited: to correct one, set a new one.
 */
export function CustomerPriceForm({
  organizationId,
  customerId,
  timeZone,
  units,
}: {
  organizationId: string;
  customerId: string;
  timeZone: string | null;
  /** Every unit of measure (a short list): each searched product's base unit caption. */
  units: Unit[];
}) {
  const form = useForm<CustomerPriceFormValues>({
    resolver: zodResolver(customerPriceFormSchema),
    defaultValues: customerPriceFormDefaults(timeZone),
  });
  const registry = useProductRegistry();
  const productById = registry.get;
  const save = useSetCustomerPrice(
    organizationId,
    customerId,
    timeZone,
    (id) => productById(id)?.baseUomId ?? "",
  );
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["effectiveFrom"], timeZone },
    form,
    submit: save.mutateAsync,
    fields: CUSTOMER_PRICE_FORM_FIELDS,
    errorFields: CUSTOMER_PRICE_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Price saved");
      form.reset(customerPriceFormDefaults(timeZone));
    },
  });
  const { errors } = form.formState;
  const chosen = useWatch({ control: form.control, name: "productId" });
  const unit = productById(chosen)?.unit;

  return (
    <form
      onSubmit={onSubmit}
      noValidate
      aria-label="Set a price"
      className="grid max-w-3xl gap-4 rounded-lg border bg-card p-4 sm:grid-cols-3"
    >
      <h2 className="text-base font-semibold sm:col-span-3">Set a price</h2>
      <div className="sm:col-span-3">
        <FormError error={formError} messages={messages} />
      </div>
      <FormField
        label="Product"
        required
        error={errors.productId?.message}
        className="grid gap-1.5 sm:col-span-3"
      >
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
                }}
                placeholder="Type a code or name"
              />
            )}
          />
        )}
      </FormField>
      <FormField
        label="Price"
        required
        description={unit ? `Per ${unit}` : undefined}
        error={errors.unitPrice?.message}
      >
        {(field) => (
          <Input {...field} inputMode="decimal" className="text-right" {...form.register("unitPrice")} />
        )}
      </FormField>
      <FormField
        label="Starts"
        required
        error={errors.effectiveFrom?.message}
        className="grid gap-1.5 sm:col-span-2"
      >
        {(field) => <Input {...field} type="datetime-local" {...form.register("effectiveFrom")} />}
      </FormField>
      <div className="sm:col-span-3">
        <FormActions align="start" submitLabel="Save price" pending={save.isPending} />
      </div>
    </form>
  );
}

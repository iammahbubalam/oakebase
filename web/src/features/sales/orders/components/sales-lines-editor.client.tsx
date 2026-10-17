"use client"; // field array, price notes and live totals

import { PlusIcon, Trash2Icon } from "lucide-react";
import {
  Controller,
  useFieldArray,
  useFormState,
  useWatch,
  type FieldErrors,
  type FieldValues,
  type Path,
  type UseFormReturn,
} from "react-hook-form";
import {
  ProductUnitSelect,
  productSearchKey,
  searchProducts,
  type ProductRegistry,
  type Unit,
} from "@/features/catalog";
import { FormField } from "@/components/patterns/form-field";
import { MoneyText } from "@/components/patterns/money-text";
import { SearchPicker } from "@/components/patterns/search-picker.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import {
  EMPTY_SALES_LINE,
  salesOrderFormTotal,
  salesOrderLineAmount,
  type SalesOrderLineValues,
} from "../schemas";

const SOURCE_TEXT = { CUSTOMER: "Customer price", CATALOG: "List price" } as const;

type SalesLinesForm = FieldValues & { lines: SalesOrderLineValues[] };

/**
 * The product lines of a sale (a sales order or a quick sale): type-ahead product, quantity, unit price with a note on
 * where the price came from, exact line and total amounts. The form decides how a price is found
 * (`onProductChosen`) and what to say when none is (`missingPriceHint`).
 */
export function SalesLinesEditor<T extends SalesLinesForm>({
  form,
  organizationId,
  units,
  registry,
  currency,
  headingId,
  totalLabel,
  onProductChosen,
  onUnitChosen,
  missingPriceHint,
}: {
  form: UseFormReturn<T>;
  organizationId: string;
  /** Every unit of measure, so a line can offer the product's other units (cases, boxes…). */
  units: readonly Unit[];
  /** The products met on this form: a chosen product is kept here, with its base unit, for the rest of the form. */
  registry: ProductRegistry;
  currency: string | null;
  headingId: string;
  /** "Order total" / "Sale total". */
  totalLabel: string;
  /** A product was chosen on a row: the form asks for its price. */
  onProductChosen: (index: number, productId: string) => void;
  /** The unit of a row changed: prices are per unit, so the form asks again. */
  onUnitChosen: (index: number, productId: string) => void;
  /** Shown under an unpriced row before any price was asked for, e.g. "Choose the customer to see the price". */
  missingPriceHint: (productId: string) => string | undefined;
}) {
  const path = (name: string) => name as Path<T>;
  const { fields, append, remove } = useFieldArray({ control: form.control, name: path("lines") as never });
  const lines = useWatch({ control: form.control, name: path("lines") }) as
    SalesOrderLineValues[] | undefined;
  // Subscribed here (not read from `form.formState`): this component is memoized, and the form object never changes.
  const errors = useFormState({ control: form.control }).errors as FieldErrors<{
    lines: Record<string, never>[];
  }> & {
    lines?: { message?: string; root?: { message?: string } } & Record<
      number,
      Record<string, { message?: string }>
    >;
  };
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;
  const productById = registry.get;
  const searchActiveProducts = searchProducts(organizationId, { activeOnly: true, units });

  return (
    <section aria-labelledby={headingId} className="rounded-lg border bg-card p-4">
      <h2 id={headingId} className="mb-3 text-base font-semibold">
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
                <FormField label="Product" labelClassName="md:sr-only" error={rowErrors?.productId?.message}>
                  {(field) => (
                    <Controller
                      control={form.control}
                      name={path(`lines.${index}.productId`)}
                      render={({ field: { value, onChange, ref } }) => (
                        <SearchPicker
                          {...field}
                          ref={ref}
                          queryKey={productSearchKey(organizationId, true)}
                          search={searchActiveProducts}
                          selected={registry.get(value as string)}
                          value={value as string}
                          onChange={(id, product) => {
                            registry.remember(product);
                            onChange(id);
                            // A new product starts in its base unit.
                            form.setValue(path(`lines.${index}.uomId`), "" as never);
                            if (id) onProductChosen(index, id);
                          }}
                          placeholder="Type a code or name"
                        />
                      )}
                    />
                  )}
                </FormField>
                <FormField label="Quantity" labelClassName="md:sr-only" error={rowErrors?.quantity?.message}>
                  {(field) => (
                    <>
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(path(`lines.${index}.quantity`))}
                      />
                      {line?.productId && productById(line.productId) && (
                        <ProductUnitSelect
                          organizationId={organizationId}
                          productId={line.productId}
                          baseUomId={productById(line.productId)!.baseUomId}
                          units={units}
                          value={line.uomId}
                          aria-label={`Unit of line ${index + 1}`}
                          onChange={(uomId) => {
                            form.setValue(path(`lines.${index}.uomId`), uomId as never);
                            onUnitChosen(index, line.productId);
                          }}
                        />
                      )}
                    </>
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
                        : line?.productId
                          ? missingPriceHint(line.productId)
                          : undefined
                  }
                >
                  {(field) => (
                    <Input
                      {...field}
                      inputMode="decimal"
                      className="text-right"
                      {...form.register(path(`lines.${index}.unitPrice`), {
                        // A price typed by hand is the user's: the "Customer price" note no longer applies.
                        onChange: () => form.setValue(path(`lines.${index}.priceSource`), "TYPED" as never),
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
            append({ ...EMPTY_SALES_LINE } as never, {
              shouldFocus: true,
              focusName: `lines.${fields.length}.productId`,
            })
          }
        >
          <PlusIcon data-icon="inline-start" />
          Add product
        </Button>
        <p className="text-sm">
          <span className="text-muted-foreground">{totalLabel} </span>
          <strong className="text-base">
            <MoneyText amount={salesOrderFormTotal(lines ?? [])} currency={currency} />
          </strong>
        </p>
      </div>
    </section>
  );
}

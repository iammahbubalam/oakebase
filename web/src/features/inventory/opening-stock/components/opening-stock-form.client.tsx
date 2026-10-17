"use client"; // a sheet of rows, live totals, one write per row

import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { CheckIcon, PlusIcon, Trash2Icon } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { Controller, useFieldArray, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { LocationOptions, soleChoiceId, type LocationChoice } from "@/components/patterns/location-options";
import { MoneyText } from "@/components/patterns/money-text";
import { SearchPicker } from "@/components/patterns/search-picker.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { productSearchKey, searchProducts, useProductRegistry, type Unit } from "@/features/catalog";
import { orgPath } from "@/lib/url/org-path";
import { batchesKeys } from "../../batches/keys";
import { fetchBatchesPage } from "../../batches/queries";
import { useOpenStock } from "../mutations";
import {
  EMPTY_OPENING_ROW,
  OPENING_STOCK_ERROR_FIELDS,
  OPENING_STOCK_FIELDS,
  openingRowValue,
  openingStockDefaults,
  openingStockSchema,
  openingTotal,
  type OpeningStockValues,
} from "../schemas";

/**
 * Enter what a place holds the day the books start. Each row becomes a stock-in adjustment with the reason "opening balance" and
 * its cost; the cost is what the books open the stock at. The total shown is the value that will appear in the books for this
 * place. Rows already written stay marked and are not sent again if a later row fails, so pressing Save again only does what is left.
 */
export function OpeningStockForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  places,
  units,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  /** The places this person may adjust (two keys applied; a place not set up to hold stock is disabled with the reason). */
  places: LocationChoice[];
  units: Unit[];
}) {
  const form = useForm<OpeningStockValues>({
    resolver: zodResolver(openingStockSchema),
    defaultValues: openingStockDefaults(timeZone, soleChoiceId(places)),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "rows" });
  const rows = useWatch({ control: form.control, name: "rows" });
  const registry = useProductRegistry();
  const [done, setDone] = useState<ReadonlySet<number>>(new Set());
  const [finished, setFinished] = useState<{ count: number } | null>(null);
  const open = useOpenStock(organizationId, timeZone);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: (values) =>
      open.mutateAsync({
        values,
        done,
        onRowDone: (index) => setDone((current) => new Set(current).add(index)),
      }),
    fields: OPENING_STOCK_FIELDS,
    errorFields: OPENING_STOCK_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Opening stock recorded");
      setFinished({ count: form.getValues("rows").length });
    },
  });
  const { errors } = form.formState;
  const searchProductsActive = searchProducts(organizationId, { activeOnly: true, units });

  if (finished) {
    return (
      <section aria-labelledby="os-done" className="grid max-w-3xl gap-3 rounded-lg border bg-card p-6">
        <h2 id="os-done" className="text-lg font-semibold">
          Opening stock recorded
        </h2>
        <p className="text-sm text-muted-foreground">
          {finished.count === 1 ? "1 product" : `${finished.count} products`} opened at a value of{" "}
          <MoneyText amount={openingTotal(rows ?? [])} currency={currency} />. The books and the stock now
          agree for this place.
        </p>
        <div className="flex flex-wrap gap-3 text-sm">
          <Link className="underline" href={orgPath(orgSlug, "/inventory/stock")}>
            See the stock
          </Link>
          <Link className="underline" href={orgPath(orgSlug, "/accounting/trial-balance")}>
            See the trial balance
          </Link>
          <Link
            className="underline"
            href={orgPath(orgSlug, "/inventory/opening-stock")}
            onClick={() => window.location.reload()}
          >
            Open another place
          </Link>
        </div>
      </section>
    );
  }

  const rowsError = errors.rows?.message ?? errors.rows?.root?.message;
  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />
      <section
        aria-labelledby="os-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <h2 id="os-details" className="text-base font-semibold sm:col-span-2">
          Place and date
        </h2>
        <FormField label="Place" required error={errors.locationId?.message}>
          {(field) => (
            <>
              {/* A half-done sheet keeps its place: the box is hidden, not disabled (a disabled field reads as empty on the next Save). */}
              <Select {...field} {...form.register("locationId")} hidden={done.size > 0}>
                {places.length !== 1 && <option value="">Choose a place…</option>}
                <LocationOptions choices={places} />
              </Select>
              {done.size > 0 && (
                <p className="text-sm">{places.find((p) => p.id === form.getValues("locationId"))?.label}</p>
              )}
            </>
          )}
        </FormField>
        <FormField
          label="Books start on"
          required
          description="The day the stock is counted in — usually the day you start using the system."
          error={errors.occurredAt?.message}
        >
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
      </section>

      <section aria-labelledby="os-rows" className="rounded-lg border bg-card p-4">
        <h2 id="os-rows" className="mb-3 text-base font-semibold">
          What the place holds
        </h2>
        <ul className="grid gap-3">
          {fields.map((row, index) => {
            const line = rows?.[index];
            const product = line?.productId ? registry.get(line.productId) : undefined;
            const value = line ? openingRowValue(line) : null;
            const rowErrors = errors.rows?.[index];
            const written = done.has(index);
            return (
              <li key={row.id}>
                <fieldset
                  disabled={written}
                  className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_minmax(0,2fr)_7rem_8rem_8rem_2.25rem] md:items-start md:border-0 md:p-0"
                >
                  <legend className="sr-only">Product {index + 1}</legend>
                  <FormField
                    label="Product"
                    labelClassName="md:sr-only"
                    error={rowErrors?.productId?.message}
                  >
                    {(field) => (
                      <Controller
                        control={form.control}
                        name={`rows.${index}.productId`}
                        render={({ field: { value: picked, onChange, ref } }) => (
                          <SearchPicker
                            {...field}
                            ref={ref}
                            queryKey={productSearchKey(organizationId, true)}
                            search={searchProductsActive}
                            selected={registry.get(picked)}
                            value={picked}
                            onChange={(id, chosen) => {
                              registry.remember(chosen);
                              onChange(id);
                              form.setValue(`rows.${index}.batchId`, "");
                            }}
                            placeholder="Type a code or name"
                          />
                        )}
                      />
                    )}
                  </FormField>
                  {product?.batchTracked ? (
                    <BatchChoice
                      organizationId={organizationId}
                      productId={product.id}
                      value={line?.batchId ?? ""}
                      onChange={(id) => form.setValue(`rows.${index}.batchId`, id, { shouldValidate: true })}
                    />
                  ) : (
                    <div className="hidden md:block" />
                  )}
                  <FormField
                    label="Quantity"
                    labelClassName="md:sr-only"
                    description={product?.unit && product.unit !== "—" ? `in ${product.unit}` : undefined}
                    error={rowErrors?.quantity?.message}
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`rows.${index}.quantity`)}
                      />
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
                        {...form.register(`rows.${index}.unitCost`)}
                      />
                    )}
                  </FormField>
                  <div className="flex items-center justify-between gap-2 md:justify-end md:pt-1.5">
                    <span className="text-sm text-muted-foreground md:sr-only">Value</span>
                    <span className="text-sm font-medium">
                      {written ? (
                        <span className="inline-flex items-center gap-1 text-muted-foreground">
                          <CheckIcon className="size-3.5" aria-hidden /> Recorded
                        </span>
                      ) : value ? (
                        <MoneyText amount={value} currency={currency} />
                      ) : (
                        "—"
                      )}
                    </span>
                  </div>
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-sm"
                    aria-label={`Remove product ${index + 1}`}
                    disabled={fields.length === 1 || written}
                    onClick={() => remove(index)}
                  >
                    <Trash2Icon />
                  </Button>
                </fieldset>
              </li>
            );
          })}
        </ul>
        {rowsError && (
          <p role="alert" className="mt-2 text-xs text-destructive">
            {rowsError}
          </p>
        )}
        <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() =>
              append(
                { ...EMPTY_OPENING_ROW },
                { shouldFocus: true, focusName: `rows.${fields.length}.productId` },
              )
            }
          >
            <PlusIcon data-icon="inline-start" />
            Add product
          </Button>
          <p className="text-sm">
            <span className="text-muted-foreground">The books will start with </span>
            <strong className="text-base">
              <MoneyText amount={openingTotal(rows ?? [])} currency={currency} />
            </strong>
          </p>
        </div>
      </section>

      <FormActions
        submitLabel={done.size > 0 ? "Record the rest" : "Record opening stock"}
        pending={open.isPending}
        cancelHref={orgPath(orgSlug, "/inventory")}
      />
    </form>
  );
}

function BatchChoice({
  organizationId,
  productId,
  value,
  onChange,
}: {
  organizationId: string;
  productId: string;
  value: string;
  onChange: (id: string) => void;
}) {
  const batches = useQuery({
    queryKey: batchesKeys.options(organizationId, productId),
    queryFn: () => fetchBatchesPage(productId, false)(undefined, 100),
  });
  return (
    <FormField label="Batch" labelClassName="md:sr-only" required>
      {(field) => (
        <Select {...field} value={value} onChange={(e) => onChange(e.target.value)}>
          <option value="">Choose a batch…</option>
          {(batches.data?.items ?? []).map((b) => (
            <option key={b.id} value={b.id}>
              {b.batchNo}
              {b.expiresOn ? ` (expires ${b.expiresOn})` : ""}
            </option>
          ))}
        </Select>
      )}
    </FormField>
  );
}

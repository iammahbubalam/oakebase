"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { Loader2Icon } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button, buttonVariants } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { isApiError } from "@/data/api/errors";
import { applyBackendFieldErrors } from "@/data/api/field-errors";
import { orgPath } from "@/lib/url/org-path";
import { useCreateProduct, useUpdateProduct } from "../mutations";
import type { ReferenceOption } from "../reference-option";
import {
  PRODUCT_ERROR_FIELDS,
  PRODUCT_FORM_FIELDS,
  productFormSchema,
  type ProductFormValues,
} from "../schemas";

export type ProductFormOptions = {
  units: ReferenceOption[];
  categories: ReferenceOption[];
  taxCodes: ReferenceOption[];
};

/** The product being edited: what the PUT needs besides the form's values. */
export type EditedProduct = {
  id: string;
  code: string;
  version: number;
  parentProductId: string | null;
  attributes: Record<string, unknown>;
};

/**
 * Create (W-029) or edit (W-030) a product. Validates for convenience, sends exactly what the
 * backend expects, and puts every backend error on the field it is about. On a 412 the user's input
 * stays and a banner offers to reload the latest version.
 */
export function ProductForm({
  organizationId,
  orgSlug,
  options,
  defaults,
  product,
}: {
  organizationId: string;
  orgSlug: string;
  options: ProductFormOptions;
  defaults: ProductFormValues;
  /** Present when editing. */
  product?: EditedProduct;
}) {
  const router = useRouter();
  const form = useForm<ProductFormValues>({
    resolver: zodResolver(productFormSchema),
    defaultValues: defaults,
  });
  const create = useCreateProduct(organizationId);
  const update = useUpdateProduct(
    organizationId,
    product ?? { id: "", version: 0, parentProductId: null, attributes: {} },
  );
  const mutation = product ? update : create;
  const [formError, setFormError] = useState<unknown>(null);
  const [messages, setMessages] = useState<string[]>([]);
  const [stale, setStale] = useState(false);
  const { errors } = form.formState;
  const batchTracked = useWatch({ control: form.control, name: "batchTracked" });

  async function onSubmit(values: ProductFormValues) {
    setFormError(null);
    setMessages([]);
    setStale(false);
    try {
      const saved = await mutation.mutateAsync(values);
      router.push(orgPath(orgSlug, `/catalog/products/${saved.id}`));
    } catch (error) {
      if (!isApiError(error)) return setFormError(error);
      if (error.category === "stale") return setStale(true);
      const known = PRODUCT_ERROR_FIELDS[error.code];
      if (known) {
        form.setError(known.field, { type: "server", message: known.message }, { shouldFocus: true });
        return;
      }
      if (error.hasFieldErrors) {
        const rest = applyBackendFieldErrors(form.setError, error.details, PRODUCT_FORM_FIELDS);
        if (rest.length === 0) return;
        setMessages(rest);
      }
      setFormError(error.toSnapshot());
    }
  }

  const pending = mutation.isPending;

  const cancelHref = orgPath(orgSlug, product ? `/catalog/products/${product.id}` : "/catalog/products");

  return (
    <form onSubmit={form.handleSubmit(onSubmit)} noValidate className="grid max-w-4xl gap-6">
      {stale && (
        <div
          // Above the fields: bring it into view next to where the user pressed Save.
          ref={(el) => el?.scrollIntoView?.({ block: "nearest", behavior: "smooth" })}
          role="alert"
          className="flex flex-wrap items-center gap-3 rounded-lg bg-status-warning px-4 py-3 text-sm text-status-warning-foreground"
        >
          <p className="flex-1">
            <strong>This product was changed by someone else</strong> since you opened it. Your changes are
            still below — reload to see the latest version, then apply them again.
          </p>
          <Button type="button" size="sm" variant="outline" onClick={() => window.location.reload()}>
            Reload
          </Button>
        </div>
      )}
      <FormError error={formError} messages={messages} />

      <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
        <legend className="px-1 text-sm font-semibold">Identity</legend>
        {product ? (
          <div className="grid gap-1.5">
            <span className="text-sm font-medium">Code</span>
            <span className="font-mono text-sm leading-8">{product.code}</span>
            <span className="text-xs text-muted-foreground">A code cannot change: documents quote it.</span>
          </div>
        ) : (
          <FormField
            label="Code"
            required
            description="Letters, digits, - and _. Cannot be changed later."
            error={errors.code?.message}
          >
            {(field) => (
              <Input
                {...field}
                className="font-mono uppercase"
                autoComplete="off"
                autoFocus
                {...form.register("code")}
              />
            )}
          </FormField>
        )}
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} autoFocus={Boolean(product)} {...form.register("name")} />}
        </FormField>
        <FormField
          label="Description"
          error={errors.description?.message}
          className="grid gap-1.5 sm:col-span-2"
        >
          {(field) => <Textarea {...field} rows={2} {...form.register("description")} />}
        </FormField>
        <FormField label="Barcode" error={errors.barcode?.message}>
          {(field) => <Input {...field} className="font-mono" {...form.register("barcode")} />}
        </FormField>
        <FormField label="Brand" error={errors.brand?.message}>
          {(field) => <Input {...field} {...form.register("brand")} />}
        </FormField>
        <FormField label="Manufacturer" error={errors.manufacturer?.message}>
          {(field) => <Input {...field} {...form.register("manufacturer")} />}
        </FormField>
        <FormField
          label="Country of origin"
          description="Two letters, e.g. BD."
          error={errors.countryOfOrigin?.message}
        >
          {(field) => (
            <Input {...field} className="uppercase" maxLength={2} {...form.register("countryOfOrigin")} />
          )}
        </FormField>
      </fieldset>

      <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
        <legend className="px-1 text-sm font-semibold">Classification</legend>
        <FormField label="Base unit" required error={errors.baseUomId?.message}>
          {(field) => (
            <Select {...field} {...form.register("baseUomId")}>
              <option value="">Choose…</option>
              <Options
                list={options.units}
                selected={defaults.baseUomId}
                show={(o) => `${o.name} (${o.code})`}
              />
            </Select>
          )}
        </FormField>
        <FormField label="Category" error={errors.categoryId?.message}>
          {(field) => (
            <Select {...field} {...form.register("categoryId")}>
              <option value="">None</option>
              <Options list={options.categories} selected={defaults.categoryId} show={(o) => o.name} />
            </Select>
          )}
        </FormField>
        <FormField label="Tax code" error={errors.taxCodeId?.message}>
          {(field) => (
            <Select {...field} {...form.register("taxCodeId")}>
              <option value="">None</option>
              <Options
                list={options.taxCodes}
                selected={defaults.taxCodeId}
                show={(o) => `${o.name} (${o.code})`}
              />
            </Select>
          )}
        </FormField>
        <FormField label="Net weight" description="A number, e.g. 0.5." error={errors.netWeight?.message}>
          {(field) => <Input {...field} inputMode="decimal" {...form.register("netWeight")} />}
        </FormField>
        <FormField
          label="Pack size"
          description="As printed, e.g. 12 x 500 ml."
          error={errors.packSize?.message}
        >
          {(field) => <Input {...field} {...form.register("packSize")} />}
        </FormField>
      </fieldset>

      <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
        <legend className="px-1 text-sm font-semibold">Stock settings</legend>
        <div className="flex items-start gap-2 sm:col-span-2">
          <Checkbox id="batchTracked" className="mt-0.5" {...form.register("batchTracked")} />
          <label htmlFor="batchTracked" className="text-sm">
            <span className="font-medium">Batch tracked</span>
            <span className="block text-xs text-muted-foreground">
              Stock is kept per batch with an expiry date — for perishables like milk.
            </span>
          </label>
        </div>
        <FormField
          label="Shelf life (days)"
          required={batchTracked}
          description={batchTracked ? "Needed for batch-tracked products." : undefined}
          error={errors.shelfLifeDays?.message}
        >
          {(field) => <Input {...field} inputMode="numeric" {...form.register("shelfLifeDays")} />}
        </FormField>
        <FormField
          label="Reorder point"
          description="Warn when stock falls to this."
          error={errors.reorderPoint?.message}
        >
          {(field) => <Input {...field} inputMode="decimal" {...form.register("reorderPoint")} />}
        </FormField>
      </fieldset>

      <div className="flex gap-2">
        <Button type="submit" disabled={pending} aria-busy={pending}>
          {pending && <Loader2Icon className="animate-spin" data-icon="inline-start" />}
          {product ? "Save changes" : "Create product"}
        </Button>
        <Link href={cancelHref} className={buttonVariants({ variant: "outline" })}>
          Cancel
        </Link>
      </div>
    </form>
  );
}

/** Active options, plus the current value even if it has since been archived (so an edit shows it). */
function Options({
  list,
  selected,
  show,
}: {
  list: ReferenceOption[];
  selected: string;
  show: (o: ReferenceOption) => string;
}) {
  return (
    <>
      {list
        .filter((o) => o.active || o.id === selected)
        .map((o) => (
          <option key={o.id} value={o.id}>
            {show(o)}
            {o.active ? "" : " (archived)"}
          </option>
        ))}
    </>
  );
}

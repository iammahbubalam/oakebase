"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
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
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: PRODUCT_FORM_FIELDS,
    errorFields: PRODUCT_ERROR_FIELDS,
    onSuccess: (saved) => router.push(orgPath(orgSlug, `/catalog/products/${saved.id}`)),
  });
  const { errors } = form.formState;
  const batchTracked = useWatch({ control: form.control, name: "batchTracked" });

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-4xl gap-6">
      {stale && (
        <StaleBanner what="this product" actionLabel="Reload" onAction={() => window.location.reload()} />
      )}
      <FormError error={formError} messages={messages} />

      <fieldset className="grid gap-4 rounded-lg border p-4 sm:grid-cols-2">
        <legend className="px-1 text-sm font-semibold">Identity</legend>
        {product ? (
          <FixedCode code={product.code} note="A code cannot change: documents quote it." />
        ) : (
          <FormField
            label="Code"
            required
            description="Letters, digits, - and _. Cannot be changed later."
            error={errors.code?.message}
          >
            {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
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
        <div className="sm:col-span-2">
          <CheckboxField
            label="Batch tracked"
            hint="Stock is kept per batch with an expiry date — for perishables like milk."
            {...form.register("batchTracked")}
          />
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

      <FormActions
        align="start"
        submitLabel={product ? "Save changes" : "Create product"}
        pending={mutation.isPending}
        cancelHref={orgPath(orgSlug, product ? `/catalog/products/${product.id}` : "/catalog/products")}
      />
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

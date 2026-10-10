"use client"; // direct purchase form manages immediate line items, costs, batches, and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm, useFieldArray } from "react-hook-form";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { useCreateDirectPurchase } from "../mutations";
import {
  DIRECT_PURCHASE_ERROR_FIELDS,
  DIRECT_PURCHASE_FORM_FIELDS,
  directPurchaseFormDefaults,
  directPurchaseFormSchema,
  type DirectPurchaseFormValues,
} from "../schemas";

export interface DirectPurchaseFormProps {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  branches: { id: string; name: string }[];
  warehouses: { id: string; name: string }[];
  suppliers: { id: string; name: string }[];
  products: { id: string; name: string; unit: string; baseUomId: string; batchTracked: boolean }[];
  defaultBranchId?: string;
  defaultWarehouseId?: string;
  defaultSupplierId?: string;
}

export function DirectPurchaseForm({
  organizationId,
  orgSlug,
  timeZone,
  branches,
  warehouses,
  suppliers,
  products,
  defaultBranchId,
  defaultWarehouseId,
  defaultSupplierId,
}: DirectPurchaseFormProps) {
  const router = useRouter();
  const form = useForm<DirectPurchaseFormValues>({
    resolver: zodResolver(directPurchaseFormSchema),
    defaultValues: directPurchaseFormDefaults(
      defaultBranchId ?? branches[0]?.id ?? "",
      defaultWarehouseId ?? warehouses[0]?.id ?? "",
      defaultSupplierId,
      timeZone,
    ),
  });

  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const create = useCreateDirectPurchase(organizationId, timeZone);

  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: DIRECT_PURCHASE_FORM_FIELDS,
    errorFields: DIRECT_PURCHASE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Direct purchase recorded");
      const id = (saved as { id?: string })?.id;
      if (id) {
        router.push(orgPath(orgSlug, `/purchasing/direct/${id}`));
      } else {
        router.push(orgPath(orgSlug, "/purchasing/direct"));
      }
    },
  });

  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} className="space-y-6">
      <FormError error={formError} messages={messages} />

      <div className="grid gap-4 rounded-lg border bg-card p-6">
        <h2 className="text-base font-semibold text-foreground">Purchase header</h2>

        <div className="grid gap-4 sm:grid-cols-3">
          <FormField label="Branch" required error={errors.branchId?.message}>
            {(field) => (
              <Select {...field} autoFocus {...form.register("branchId")}>
                {branches.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </Select>
            )}
          </FormField>

          <FormField label="Receiving warehouse" required error={errors.warehouseId?.message}>
            {(field) => (
              <Select {...field} {...form.register("warehouseId")}>
                {warehouses.map((w) => (
                  <option key={w.id} value={w.id}>
                    {w.name}
                  </option>
                ))}
              </Select>
            )}
          </FormField>

          <FormField label="Supplier" required error={errors.supplierId?.message}>
            {(field) => (
              <Select {...field} {...form.register("supplierId")}>
                <option value="">Select supplier…</option>
                {suppliers.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name}
                  </option>
                ))}
              </Select>
            )}
          </FormField>
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <FormField label="Occurred at" required error={errors.occurredAt?.message}>
            {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
          </FormField>

          <FormField label="Memo / notes" error={errors.memo?.message}>
            {(field) => (
              <Textarea
                {...field}
                rows={2}
                placeholder="Purchase memo or vendor reference…"
                {...form.register("memo")}
              />
            )}
          </FormField>
        </div>
      </div>

      <div className="rounded-lg border bg-card p-6">
        <div className="mb-4 flex items-center justify-between">
          <h2 className="text-base font-semibold text-foreground">Purchased items</h2>
          <Button
            type="button"
            size="sm"
            variant="outline"
            onClick={() =>
              append({
                id: crypto.randomUUID(),
                productId: products[0]?.id ?? "",
                uomId: products[0]?.baseUomId ?? "",
                quantity: "1",
                unitCost: "0",
                batchNo: "",
                manufacturedOn: "",
                expiresOn: "",
              })
            }
          >
            Add item
          </Button>
        </div>

        {fields.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            No items added. Click &quot;Add item&quot; to specify products purchased on the spot.
          </p>
        ) : (
          <div className="space-y-4">
            {fields.map((field, idx) => {
              const selectedProduct = products.find((p) => p.id === form.watch(`lines.${idx}.productId`));

              return (
                <div key={field.id} className="space-y-3 rounded-md border p-4">
                  <div className="flex items-end gap-3">
                    <div className="flex-1">
                      <FormField label="Product" required error={errors.lines?.[idx]?.productId?.message}>
                        {(ctrl) => (
                          <Select
                            {...ctrl}
                            {...form.register(`lines.${idx}.productId`, {
                              onChange: (e) => {
                                const prod = products.find((p) => p.id === e.target.value);
                                if (prod) {
                                  form.setValue(`lines.${idx}.uomId`, prod.baseUomId);
                                }
                              },
                            })}
                          >
                            {products.map((p) => (
                              <option key={p.id} value={p.id}>
                                {p.name} ({p.unit})
                              </option>
                            ))}
                          </Select>
                        )}
                      </FormField>
                    </div>

                    <div className="w-32">
                      <FormField label="Quantity" required error={errors.lines?.[idx]?.quantity?.message}>
                        {(ctrl) => (
                          <Input
                            {...ctrl}
                            type="text"
                            inputMode="decimal"
                            placeholder="1"
                            {...form.register(`lines.${idx}.quantity`)}
                          />
                        )}
                      </FormField>
                    </div>

                    <div className="w-36">
                      <FormField label="Unit cost" required error={errors.lines?.[idx]?.unitCost?.message}>
                        {(ctrl) => (
                          <Input
                            {...ctrl}
                            type="text"
                            inputMode="decimal"
                            placeholder="0.00"
                            {...form.register(`lines.${idx}.unitCost`)}
                          />
                        )}
                      </FormField>
                    </div>

                    <Button
                      type="button"
                      variant="ghost"
                      className="text-destructive hover:text-destructive"
                      onClick={() => remove(idx)}
                    >
                      Remove
                    </Button>
                  </div>

                  {selectedProduct?.batchTracked && (
                    <div className="grid gap-3 rounded-sm bg-muted/40 p-3 sm:grid-cols-3">
                      <FormField label="Batch number" error={errors.lines?.[idx]?.batchNo?.message}>
                        {(ctrl) => (
                          <Input {...ctrl} placeholder="LOT #" {...form.register(`lines.${idx}.batchNo`)} />
                        )}
                      </FormField>

                      <FormField label="Manufactured on" error={errors.lines?.[idx]?.manufacturedOn?.message}>
                        {(ctrl) => (
                          <Input {...ctrl} type="date" {...form.register(`lines.${idx}.manufacturedOn`)} />
                        )}
                      </FormField>

                      <FormField label="Expires on" error={errors.lines?.[idx]?.expiresOn?.message}>
                        {(ctrl) => (
                          <Input {...ctrl} type="date" {...form.register(`lines.${idx}.expiresOn`)} />
                        )}
                      </FormField>
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </div>

      <FormActions submitLabel="Record direct purchase" pending={create.isPending} />
    </form>
  );
}

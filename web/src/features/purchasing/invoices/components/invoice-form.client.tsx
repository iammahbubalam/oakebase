"use client"; // invoice form manages line items, dates, and submission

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
import { useCreateSupplierInvoice } from "../mutations";
import {
  INVOICE_ERROR_FIELDS,
  INVOICE_FORM_FIELDS,
  invoiceFormDefaults,
  supplierInvoiceFormSchema,
  type SupplierInvoiceFormValues,
} from "../schemas";

export interface InvoiceFormProps {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  branches: { id: string; name: string }[];
  suppliers: { id: string; name: string }[];
  defaultBranchId?: string;
  defaultSupplierId?: string;
}

export function SupplierInvoiceForm({
  organizationId,
  orgSlug,
  timeZone,
  branches,
  suppliers,
  defaultBranchId,
  defaultSupplierId,
}: InvoiceFormProps) {
  const router = useRouter();
  const form = useForm<SupplierInvoiceFormValues>({
    resolver: zodResolver(supplierInvoiceFormSchema),
    defaultValues: invoiceFormDefaults(defaultBranchId ?? branches[0]?.id ?? "", defaultSupplierId, timeZone),
  });

  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const create = useCreateSupplierInvoice(organizationId, timeZone);

  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: INVOICE_FORM_FIELDS,
    errorFields: INVOICE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Supplier invoice recorded");
      const id = (saved as { id?: string })?.id;
      if (id) {
        router.push(orgPath(orgSlug, `/purchasing/invoices/${id}`));
      } else {
        router.push(orgPath(orgSlug, "/purchasing/invoices"));
      }
    },
  });

  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} className="space-y-6">
      <FormError error={formError} messages={messages} />

      <div className="grid gap-4 rounded-lg border bg-card p-6">
        <h2 className="text-base font-semibold text-foreground">Invoice header</h2>

        <div className="grid gap-4 sm:grid-cols-2">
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

        <div className="grid gap-4 sm:grid-cols-3">
          <FormField label="Supplier invoice #" required error={errors.supplierInvoiceNo?.message}>
            {(field) => (
              <Input {...field} placeholder="e.g. INV-2026-0045" {...form.register("supplierInvoiceNo")} />
            )}
          </FormField>

          <FormField label="Invoice date" required error={errors.invoiceDate?.message}>
            {(field) => <Input {...field} type="date" {...form.register("invoiceDate")} />}
          </FormField>

          <FormField label="Due date" error={errors.dueDate?.message}>
            {(field) => <Input {...field} type="date" {...form.register("dueDate")} />}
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
                placeholder="Internal memo or notes…"
                {...form.register("memo")}
              />
            )}
          </FormField>
        </div>
      </div>

      <div className="rounded-lg border bg-card p-6">
        <div className="mb-4 flex items-center justify-between">
          <h2 className="text-base font-semibold text-foreground">Billed receipt lines</h2>
          <Button
            type="button"
            size="sm"
            variant="outline"
            onClick={() =>
              append({
                goodsReceiptLineId: crypto.randomUUID(),
                quantity: "1",
                unitCost: "0",
                taxCodeId: "",
              })
            }
          >
            Add line
          </Button>
        </div>

        {fields.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            No lines added yet. Click &quot;Add line&quot; to specify billed receipt lines.
          </p>
        ) : (
          <div className="space-y-4">
            {fields.map((field, idx) => (
              <div key={field.id} className="flex items-end gap-3 rounded-md border p-3">
                <div className="flex-1">
                  <FormField
                    label="Receipt line ID"
                    required
                    error={errors.lines?.[idx]?.goodsReceiptLineId?.message}
                  >
                    {(ctrl) => (
                      <Input
                        {...ctrl}
                        placeholder="Goods receipt line ID"
                        {...form.register(`lines.${idx}.goodsReceiptLineId`)}
                      />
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
            ))}
          </div>
        )}
      </div>

      <FormActions submitLabel="Record invoice" pending={create.isPending} />
    </form>
  );
}

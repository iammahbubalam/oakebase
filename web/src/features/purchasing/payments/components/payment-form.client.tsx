"use client"; // payment form manages settlement inputs, amounts, and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { PAYMENT_METHOD_LABELS } from "../mappers";
import { useCreateSupplierPayment } from "../mutations";
import {
  PAYMENT_ERROR_FIELDS,
  PAYMENT_FORM_FIELDS,
  PAYMENT_METHODS,
  PAID_DOCUMENT_TYPES,
  paymentFormDefaults,
  supplierPaymentFormSchema,
  type SupplierPaymentFormValues,
} from "../schemas";

export interface PaymentFormProps {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  branches: { id: string; name: string }[];
  suppliers: { id: string; name: string }[];
  defaultBranchId?: string;
  defaultSupplierId?: string;
  defaultPaidDocumentType?: "SUPPLIER_INVOICE" | "DIRECT_PURCHASE";
  defaultPaidDocumentId?: string;
  defaultAmount?: string;
}

export function SupplierPaymentForm({
  organizationId,
  orgSlug,
  timeZone,
  branches,
  suppliers,
  defaultBranchId,
  defaultSupplierId,
  defaultPaidDocumentType,
  defaultPaidDocumentId,
  defaultAmount,
}: PaymentFormProps) {
  const router = useRouter();
  const form = useForm<SupplierPaymentFormValues>({
    resolver: zodResolver(supplierPaymentFormSchema),
    defaultValues: paymentFormDefaults(
      defaultBranchId ?? branches[0]?.id ?? "",
      defaultSupplierId,
      defaultPaidDocumentType,
      defaultPaidDocumentId,
      defaultAmount,
      timeZone,
    ),
  });

  const create = useCreateSupplierPayment(organizationId, timeZone);

  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: PAYMENT_FORM_FIELDS,
    errorFields: PAYMENT_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Supplier payment recorded");
      const id = (saved as { id?: string })?.id;
      if (id) {
        router.push(orgPath(orgSlug, `/purchasing/payments/${id}`));
      } else {
        router.push(orgPath(orgSlug, "/purchasing/payments"));
      }
    },
  });

  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} className="space-y-6">
      <FormError error={formError} messages={messages} />

      <div className="grid gap-4 rounded-lg border bg-card p-6">
        <h2 className="text-base font-semibold text-foreground">Payment details</h2>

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

        <div className="grid gap-4 sm:grid-cols-2">
          <FormField label="Paid document type" required error={errors.paidDocumentType?.message}>
            {(field) => (
              <Select {...field} {...form.register("paidDocumentType")}>
                {PAID_DOCUMENT_TYPES.map((t) => (
                  <option key={t} value={t}>
                    {t === "SUPPLIER_INVOICE" ? "Supplier Invoice" : "Direct Purchase"}
                  </option>
                ))}
              </Select>
            )}
          </FormField>

          <FormField label="Document ID" required error={errors.paidDocumentId?.message}>
            {(field) => <Input {...field} placeholder="Document UUID" {...form.register("paidDocumentId")} />}
          </FormField>
        </div>

        <div className="grid gap-4 sm:grid-cols-3">
          <FormField label="Payment amount" required error={errors.amount?.message}>
            {(field) => (
              <Input
                {...field}
                type="text"
                inputMode="decimal"
                placeholder="0.00"
                {...form.register("amount")}
              />
            )}
          </FormField>

          <FormField label="Payment method" required error={errors.paymentMethod?.message}>
            {(field) => (
              <Select {...field} {...form.register("paymentMethod")}>
                {PAYMENT_METHODS.map((m) => (
                  <option key={m} value={m}>
                    {PAYMENT_METHOD_LABELS[m]}
                  </option>
                ))}
              </Select>
            )}
          </FormField>

          <FormField label="Reference / TXN #" error={errors.reference?.message}>
            {(field) => (
              <Input {...field} placeholder="e.g. Check # or Bank Ref" {...form.register("reference")} />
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
                placeholder="Internal memo or payment notes…"
                {...form.register("memo")}
              />
            )}
          </FormField>
        </div>
      </div>

      <FormActions submitLabel="Record payment" pending={create.isPending} />
    </form>
  );
}

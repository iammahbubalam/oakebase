"use client"; // order form manages lines, totals, and submission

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
import { useCreatePurchaseOrder } from "../mutations";
import {
  PO_ERROR_FIELDS,
  purchaseOrderFormSchema,
  poFormDefaults,
  type PurchaseOrderFormValues,
} from "../schemas";

export interface POFormProps {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  suppliers: { id: string; name: string }[];
  branches: { id: string; name: string }[];
  products: { id: string; name: string; unit: string }[];
}

export function PurchaseOrderForm({ ...props }: POFormProps) {
  const router = useRouter();
  const form = useForm<PurchaseOrderFormValues>({
    resolver: zodResolver(purchaseOrderFormSchema),
    defaultValues: poFormDefaults(props.branches[0]?.id ?? ""),
  });

  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const create = useCreatePurchaseOrder(props.organizationId, props.timeZone);

  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    errorFields: PO_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Purchase order drafted");
      router.push(orgPath(props.orgSlug, "/purchasing/orders"));
    },
  });

  return (
    <form onSubmit={onSubmit} className="space-y-6">
      <FormError error={formError} messages={messages} />
      {/* ... Add FormFields for Branch, Supplier, Lines ... */}
      <Button type="button" onClick={() => append({ id: crypto.randomUUID(), productId: "", quantity: "1", unitCost: "0" })}>
        Add Product
      </Button>
      <FormActions submitLabel="Draft PO" pending={create.isPending} />
    </form>
  );
}

"use client"; // a small form: state, validation, submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import * as z from "zod/mini";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import type { PriceShown } from "../mappers";
import { useSetPrice } from "../mutations";

const schema = z.object({
  price: z
    .string()
    .check(
      z.refine((v) => /^[0-9]+(\.[0-9]{1,4})?$/.test(v.trim()), "An amount, e.g. 75.50 (up to 4 decimals)."),
    ),
});
type Values = z.infer<typeof schema>;

/** Set or change the selling price. The current version goes as `If-Match` (412 if it changed meanwhile). */
export function SetPriceForm({
  organizationId,
  productId,
  current,
}: {
  organizationId: string;
  productId: string;
  current: PriceShown | null;
}) {
  const router = useRouter();
  const form = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { price: "" } });
  const setPrice = useSetPrice(organizationId, productId, current?.version ?? null);
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: (values) => setPrice.mutateAsync(values.price.trim()),
    fields: ["price"],
    onSuccess: () => form.reset({ price: "" }),
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-3">
      {stale && <StaleBanner what="the price" onAction={() => router.refresh()} />}
      <FormError error={formError} messages={messages} />
      <div className="flex items-end gap-2">
        <FormField
          label={current ? "New price" : "Price"}
          error={errors.price?.message}
          className="grid flex-1 gap-1.5"
        >
          {(field) => (
            <Input {...field} inputMode="decimal" placeholder="75.50" {...form.register("price")} />
          )}
        </FormField>
        <Button
          type="submit"
          size="sm"
          disabled={setPrice.isPending}
          aria-busy={setPrice.isPending}
          className="mb-px"
        >
          {current ? "Change price" : "Set price"}
        </Button>
      </div>
    </form>
  );
}

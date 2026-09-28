"use client"; // a small form: state, validation, submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useForm } from "react-hook-form";
import * as z from "zod/mini";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { isApiError } from "@/data/api/errors";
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
  const [error, setError] = useState<unknown>(null);
  const [stale, setStale] = useState(false);
  const { errors } = form.formState;

  async function onSubmit(values: Values) {
    setError(null);
    setStale(false);
    try {
      await setPrice.mutateAsync(values.price.trim());
      form.reset({ price: "" });
    } catch (e) {
      if (isApiError(e) && e.category === "stale") setStale(true);
      else setError(isApiError(e) ? e.toSnapshot() : e);
    }
  }

  return (
    <form onSubmit={form.handleSubmit(onSubmit)} noValidate className="grid gap-3">
      {stale && (
        <div
          role="alert"
          className="flex items-center gap-3 rounded-lg bg-status-warning px-3 py-2 text-sm text-status-warning-foreground"
        >
          <p className="flex-1">Someone else changed the price meanwhile.</p>
          <Button type="button" size="sm" variant="outline" onClick={() => router.refresh()}>
            Show the latest
          </Button>
        </div>
      )}
      <FormError error={error} />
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

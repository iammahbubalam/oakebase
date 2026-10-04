"use client"; // a small form: state, validation, submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import * as z from "zod/mini";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { useAddConversion } from "../mutations";
import type { ReferenceOption } from "../reference-option";

const schema = z
  .object({
    fromUomId: z.string().check(z.minLength(1, "Choose a unit.")),
    toUomId: z.string().check(z.minLength(1, "Choose a unit.")),
    factor: z
      .string()
      .check(
        z.refine(
          (v) => /^[0-9]+(\.[0-9]{1,6})?$/.test(v.trim()) && Number(v) > 0,
          "A number greater than 0.",
        ),
      ),
  })
  .check(
    z.refine((v) => v.fromUomId !== v.toUomId, { message: "Choose two different units.", path: ["toUomId"] }),
  );
type Values = z.infer<typeof schema>;

/** Business errors of `POST …/conversions` that belong to a field (error catalog wording). */
const ERROR_FIELDS: Record<string, FieldErrorRule<Values>> = {
  "PRODUCT.CONVERSION_SAME_UNIT": {
    field: "toUomId",
    message: "A conversion must be between two different units.",
  },
  "PRODUCT.CONVERSION_FACTOR_NOT_POSITIVE": {
    field: "factor",
    message: "A conversion factor must be greater than zero.",
  },
  "PRODUCT.CONVERSION_EXISTS": {
    field: "toUomId",
    message: "This product already has a conversion between these two units.",
  },
};

/** Add `1 <from> = <factor> <to>` (W-032). */
export function AddConversionForm({
  productId,
  units,
  baseUomId,
}: {
  productId: string;
  units: ReferenceOption[];
  baseUomId: string;
}) {
  const form = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { fromUomId: "", toUomId: baseUomId, factor: "" },
  });
  const add = useAddConversion(productId);
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: (values) => add.mutateAsync({ ...values, factor: values.factor.trim() }),
    fields: ["fromUomId", "toUomId", "factor"],
    errorFields: ERROR_FIELDS,
    onSuccess: () => form.reset({ fromUomId: "", toUomId: baseUomId, factor: "" }),
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-3">
      <p className="text-sm font-medium">Add a conversion</p>
      <FormError error={formError} messages={messages} />
      <div className="grid items-start gap-3 sm:grid-cols-[1fr_auto_1fr]">
        <FormField label="1 of this unit" error={errors.fromUomId?.message}>
          {(field) => (
            <Select {...field} {...form.register("fromUomId")}>
              <option value="">Choose…</option>
              {units.map((u) => (
                <option key={u.id} value={u.id}>
                  {u.name} ({u.code})
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField label="equals" error={errors.factor?.message}>
          {(field) => (
            <Input
              {...field}
              inputMode="decimal"
              placeholder="24"
              className="w-28"
              {...form.register("factor")}
            />
          )}
        </FormField>
        <FormField label="of this unit" error={errors.toUomId?.message}>
          {(field) => (
            <Select {...field} {...form.register("toUomId")}>
              {units.map((u) => (
                <option key={u.id} value={u.id}>
                  {u.name} ({u.code})
                </option>
              ))}
            </Select>
          )}
        </FormField>
      </div>
      <div>
        <Button type="submit" size="sm" variant="outline" disabled={add.isPending} aria-busy={add.isPending}>
          Add conversion
        </Button>
      </div>
    </form>
  );
}

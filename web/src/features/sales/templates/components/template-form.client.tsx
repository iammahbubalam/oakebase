"use client"; // form state, slot rows and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { PlusIcon, Trash2Icon } from "lucide-react";
import { Controller, useFieldArray, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { WEEKDAYS, type Template } from "../mappers";
import { useCreateTemplate, useUpdateTemplate } from "../mutations";
import {
  EMPTY_SLOT,
  SLOT_KINDS,
  SLOT_KIND_LABELS,
  TEMPLATE_ERROR_FIELDS,
  TEMPLATE_FORM_FIELDS,
  newTemplateFormSchema,
  templateFormDefaults,
  templateFormSchema,
  templateToFormValues,
  type TemplateFormValues,
} from "../schemas";

type Product = { id: string; code: string; name: string; unit: string; baseUomId: string };

/**
 * Create or change a customer's standing order: what is delivered on which days. Creating also asks where it
 * delivers from (fixed afterwards, as the backend does not change it). Changing sends the version that was shown;
 * if someone else saved meanwhile, the page offers the latest.
 */
export function TemplateForm({
  organizationId,
  customerId,
  today,
  branches,
  warehouses,
  products,
  template,
  onDone,
}: {
  organizationId: string;
  customerId: string;
  /** Today in the organization's clock (`YYYY-MM-DD`): the default first day. */
  today: string;
  branches: { id: string; name: string }[];
  warehouses: { id: string; code: string; name: string }[];
  products: Product[];
  /** Given: change this one. Missing: create. */
  template?: Template;
  onDone?: () => void;
}) {
  const editing = Boolean(template);
  const form = useForm<TemplateFormValues>({
    resolver: zodResolver(editing ? templateFormSchema : newTemplateFormSchema()),
    defaultValues: template
      ? templateToFormValues(template)
      : templateFormDefaults(
          {
            branchId: branches.length === 1 ? (branches[0]?.id ?? "") : "",
            warehouseId: warehouses.length === 1 ? (warehouses[0]?.id ?? "") : "",
          },
          today,
        ),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "slots" });
  const slots = useWatch({ control: form.control, name: "slots" });
  const productById = (id: string) => products.find((p) => p.id === id);
  const uomOf = (id: string) => productById(id)?.baseUomId ?? "";
  const create = useCreateTemplate(organizationId, customerId, uomOf);
  const update = useUpdateTemplate(organizationId, template ?? { id: "", version: 0 }, uomOf);
  const mutation = editing ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: TEMPLATE_FORM_FIELDS,
    errorFields: TEMPLATE_ERROR_FIELDS,
    onSuccess: () => {
      toast.success(editing ? "Standing order saved" : "Standing order created");
      onDone?.();
    },
  });
  const { errors } = form.formState;
  const hasWeekday = (slots ?? []).some((s) => s.kind === "WEEKDAY");
  const options: PickerOption[] = products.map((p) => ({
    id: p.id,
    label: `${p.code} — ${p.name}`,
    keys: [p.code],
  }));
  const slotsError = errors.slots?.message ?? errors.slots?.root?.message;

  return (
    <form onSubmit={onSubmit} noValidate aria-label="Standing order" className="grid max-w-4xl gap-6">
      {stale && (
        <p role="alert" className="rounded-md border border-destructive/40 p-3 text-sm text-destructive">
          Someone saved this standing order after you opened it. Reload the page to see the latest, then make
          your change again.
        </p>
      )}
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="st-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-3"
      >
        <h2 id="st-details" className="text-base font-semibold sm:col-span-3">
          Schedule
        </h2>
        {!editing && (
          <>
            <FormField label="Delivers from warehouse" required error={errors.warehouseId?.message}>
              {(field) => (
                <Select {...field} {...form.register("warehouseId")}>
                  {warehouses.length !== 1 && <option value="">Choose a warehouse…</option>}
                  {warehouses.map((w) => (
                    <option key={w.id} value={w.id}>
                      {w.name} ({w.code})
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
            <FormField label="Branch" required error={errors.branchId?.message}>
              {(field) => (
                <Select {...field} {...form.register("branchId")}>
                  {branches.length !== 1 && <option value="">Choose a branch…</option>}
                  {branches.map((b) => (
                    <option key={b.id} value={b.id}>
                      {b.name}
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
            <div className="hidden sm:block" />
          </>
        )}
        <FormField label="First day" required error={errors.startsOn?.message}>
          {(field) => <Input {...field} type="date" {...form.register("startsOn")} />}
        </FormField>
        <FormField
          label="Last day"
          description="Optional. Empty means no end."
          error={errors.endsOn?.message}
        >
          {(field) => <Input {...field} type="date" {...form.register("endsOn")} />}
        </FormField>
        {hasWeekday && (
          <FormField
            label="Every … weeks"
            description="1 = every week; 2 = every other week."
            error={errors.everyNWeeks?.message}
          >
            {(field) => <Input {...field} inputMode="numeric" {...form.register("everyNWeeks")} />}
          </FormField>
        )}
        <FormField
          label="Memo"
          description="Optional."
          error={errors.memo?.message}
          className="grid gap-1.5 sm:col-span-3"
        >
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="st-slots" className="rounded-lg border bg-card p-4">
        <h2 id="st-slots" className="mb-3 text-base font-semibold">
          What is delivered when
        </h2>
        <ul className="grid gap-3">
          {fields.map((row, index) => {
            const slot = slots?.[index];
            const rowErrors = errors.slots?.[index];
            return (
              <li key={row.id}>
                <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[10rem_9rem_minmax(0,2fr)_7rem_2.25rem] md:items-start">
                  <legend className="sr-only">Delivery {index + 1}</legend>
                  <FormField label="When" error={rowErrors?.kind?.message}>
                    {(field) => (
                      <Select {...field} {...form.register(`slots.${index}.kind`)}>
                        {SLOT_KINDS.map((k) => (
                          <option key={k} value={k}>
                            {SLOT_KIND_LABELS[k]}
                          </option>
                        ))}
                      </Select>
                    )}
                  </FormField>
                  {slot?.kind === "WEEKDAY" ? (
                    <FormField label="Weekday" error={rowErrors?.weekday?.message}>
                      {(field) => (
                        <Select {...field} {...form.register(`slots.${index}.weekday`)}>
                          {WEEKDAYS.map((name, i) => (
                            <option key={name} value={String(i + 1)}>
                              {name}
                            </option>
                          ))}
                        </Select>
                      )}
                    </FormField>
                  ) : slot?.kind === "MONTH_DAY" ? (
                    <FormField label="Day of month" error={rowErrors?.monthDay?.message}>
                      {(field) => (
                        <Input {...field} inputMode="numeric" {...form.register(`slots.${index}.monthDay`)} />
                      )}
                    </FormField>
                  ) : slot?.kind === "DATE" ? (
                    <FormField label="Date" error={rowErrors?.onDate?.message}>
                      {(field) => (
                        <Input {...field} type="date" {...form.register(`slots.${index}.onDate`)} />
                      )}
                    </FormField>
                  ) : (
                    <div className="hidden md:block" />
                  )}
                  <FormField label="Product" error={rowErrors?.productId?.message}>
                    {(field) => (
                      <Controller
                        control={form.control}
                        name={`slots.${index}.productId`}
                        render={({ field: { value, onChange, ref } }) => (
                          <OptionPicker
                            {...field}
                            ref={ref}
                            options={options}
                            value={value}
                            onChange={onChange}
                            placeholder="Type a code or name"
                          />
                        )}
                      />
                    )}
                  </FormField>
                  <FormField
                    label="Quantity"
                    error={rowErrors?.quantity?.message}
                    description={slot?.productId ? productById(slot.productId)?.unit : undefined}
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`slots.${index}.quantity`)}
                      />
                    )}
                  </FormField>
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-sm"
                    aria-label={`Remove delivery ${index + 1}`}
                    disabled={fields.length === 1}
                    onClick={() => remove(index)}
                    className="md:mt-6"
                  >
                    <Trash2Icon />
                  </Button>
                </fieldset>
              </li>
            );
          })}
        </ul>
        {slotsError && (
          <p role="alert" className="mt-2 text-xs text-destructive">
            {slotsError}
          </p>
        )}
        <div className="mt-4">
          <Button type="button" variant="outline" size="sm" onClick={() => append({ ...EMPTY_SLOT })}>
            <PlusIcon data-icon="inline-start" />
            Add delivery
          </Button>
        </div>
      </section>

      <FormActions
        align="start"
        submitLabel={editing ? "Save changes" : "Create standing order"}
        pending={mutation.isPending}
      />
    </form>
  );
}

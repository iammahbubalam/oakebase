"use client"; // form state, live balance and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { PlusIcon, Trash2Icon } from "lucide-react";
import { useRouter } from "next/navigation";
import { Controller, useFieldArray, useForm, useFormState, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { LocationOptions, type LocationChoice } from "@/components/patterns/location-options";
import { MoneyText } from "@/components/patterns/money-text";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { MONEY_SCALE, formatDecimal, parseDecimal, subtractDecimals, trimDecimal } from "@/domain/decimal";
import { orgPath } from "@/lib/url/org-path";
import { usePostJournalEntry } from "../mutations";
import {
  EMPTY_JOURNAL_LINE,
  JOURNAL_ERROR_FIELDS,
  JOURNAL_FORM_FIELDS,
  journalFormDefaults,
  journalFormSchema,
  journalTotals,
  type JournalFormValues,
} from "../schemas";
import { SOURCE_TYPE_LABELS } from "../source-document";

/**
 * Post a manual journal entry: pick accounts by typing a code or name, enter each line as a debit or a credit, and
 * watch the two totals — *Post entry* is only meaningful when they are equal and above 0. Posting needs an open fiscal
 * period for the date; the backend's refusal is shown on the date.
 */
export function JournalForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  places,
  orgUnits,
  accounts,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  /** Places an entry may be tagged with (never the system in-transit place). */
  places: LocationChoice[];
  /** Org units an entry may be tagged with (the ones the person can read). */
  orgUnits: LocationChoice[];
  /** Postable, active accounts only. */
  accounts: { id: string; code: string; name: string }[];
}) {
  const router = useRouter();
  const form = useForm<JournalFormValues>({
    resolver: zodResolver(journalFormSchema),
    defaultValues: journalFormDefaults("", timeZone),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const lines = useWatch({ control: form.control, name: "lines" });
  // Subscribed here: the form object never changes, so reading `form.formState` would not re-render this component.
  const { errors } = useFormState({ control: form.control });
  const post = usePostJournalEntry(organizationId, timeZone);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: post.mutateAsync,
    fields: JOURNAL_FORM_FIELDS,
    errorFields: JOURNAL_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(`${saved.entryNo} posted`);
      router.push(orgPath(orgSlug, `/accounting/journal/${saved.id}`));
    },
  });

  const totals = journalTotals(lines ?? []);
  const difference = subtractDecimals(totals.debit, totals.credit, MONEY_SCALE);
  const options: PickerOption[] = accounts.map((a) => ({
    id: a.id,
    label: `${a.code} — ${a.name}`,
    keys: [a.code],
  }));
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;

  /** Fill the other side with what is missing, so the entry balances with one click. */
  function balanceWithLine() {
    const rows = form.getValues("lines");
    const index = rows.findIndex((l) => !l.debit.trim() && !l.credit.trim());
    const target = index >= 0 ? index : rows.length;
    if (index < 0) append({ ...EMPTY_JOURNAL_LINE });
    const gap = parseDecimal(difference, MONEY_SCALE);
    if (gap === 0n) return;
    const side = gap > 0n ? "credit" : "debit";
    const size = formatDecimal(gap < 0n ? -gap : gap, MONEY_SCALE);
    form.setValue(`lines.${target}.${side}`, trimDecimal(size));
  }

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="je-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-3"
      >
        <h2 id="je-details" className="text-base font-semibold sm:col-span-3">
          Entry details
        </h2>
        <FormField label="Date and time" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField
          label="Place"
          description="Leave empty for an entry that belongs to the whole company."
          error={errors.locationId?.message}
        >
          {(field) => (
            <Select {...field} {...form.register("locationId")}>
              <option value="">Whole company (no place)</option>
              <LocationOptions choices={places} />
            </Select>
          )}
        </FormField>
        {orgUnits.length > 0 && (
          <FormField
            label="Org unit"
            description="Optional. Who is responsible, for reports by region or branch."
            error={errors.orgUnitId?.message}
          >
            {(field) => (
              <Select {...field} {...form.register("orgUnitId")}>
                <option value="">None</option>
                <LocationOptions choices={orgUnits} />
              </Select>
            )}
          </FormField>
        )}
        <FormField label="Kind" error={errors.sourceDocType?.message}>
          {(field) => (
            <Select {...field} {...form.register("sourceDocType")}>
              <option value="MANUAL">{SOURCE_TYPE_LABELS.MANUAL}</option>
              <option value="OPENING_BALANCE">{SOURCE_TYPE_LABELS.OPENING_BALANCE}</option>
            </Select>
          )}
        </FormField>
        <FormField
          label="Memo"
          description="Optional. Why this entry."
          error={errors.memo?.message}
          className="grid gap-1.5 sm:col-span-3"
        >
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="je-lines" className="rounded-lg border bg-card p-4">
        <h2 id="je-lines" className="mb-3 text-base font-semibold">
          Lines
        </h2>
        <div
          aria-hidden
          className="mb-1 hidden gap-3 px-1 text-xs font-medium text-muted-foreground md:grid md:grid-cols-[minmax(0,3fr)_8rem_8rem_minmax(0,2fr)_2.25rem]"
        >
          <span>Account</span>
          <span className="text-right">Debit</span>
          <span className="text-right">Credit</span>
          <span>Description</span>
          <span />
        </div>
        <ul className="grid gap-3">
          {fields.map((row, index) => {
            const rowErrors = errors.lines?.[index];
            return (
              <li key={row.id}>
                <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_8rem_8rem_minmax(0,2fr)_2.25rem] md:items-start md:border-0 md:p-0">
                  <legend className="sr-only">Line {index + 1}</legend>
                  <FormField
                    label="Account"
                    labelClassName="md:sr-only"
                    error={rowErrors?.accountId?.message}
                  >
                    {(field) => (
                      <Controller
                        control={form.control}
                        name={`lines.${index}.accountId`}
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
                  <FormField label="Debit" labelClassName="md:sr-only" error={rowErrors?.debit?.message}>
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.debit`)}
                      />
                    )}
                  </FormField>
                  <FormField label="Credit" labelClassName="md:sr-only" error={rowErrors?.credit?.message}>
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.credit`)}
                      />
                    )}
                  </FormField>
                  <FormField
                    label="Description"
                    labelClassName="md:sr-only"
                    error={rowErrors?.description?.message}
                  >
                    {(field) => <Input {...field} {...form.register(`lines.${index}.description`)} />}
                  </FormField>
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-sm"
                    aria-label={`Remove line ${index + 1}`}
                    disabled={fields.length <= 2}
                    onClick={() => remove(index)}
                  >
                    <Trash2Icon />
                  </Button>
                </fieldset>
              </li>
            );
          })}
        </ul>
        {linesError && (
          <p role="alert" className="mt-2 text-xs text-destructive">
            {linesError}
          </p>
        )}
        <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
          <div className="flex gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() =>
                append(
                  { ...EMPTY_JOURNAL_LINE },
                  { shouldFocus: true, focusName: `lines.${fields.length}.accountId` },
                )
              }
            >
              <PlusIcon data-icon="inline-start" />
              Add line
            </Button>
            {!totals.balanced && (
              <Button type="button" variant="ghost" size="sm" onClick={balanceWithLine}>
                Balance with a line
              </Button>
            )}
          </div>
          <p className="text-sm" role="status">
            <span className="text-muted-foreground">Debits </span>
            <strong>
              <MoneyText amount={totals.debit} currency={currency} />
            </strong>
            <span className="text-muted-foreground"> · Credits </span>
            <strong>
              <MoneyText amount={totals.credit} currency={currency} />
            </strong>
            {totals.balanced ? (
              <span className="ml-2 text-status-success-foreground">Balanced</span>
            ) : (
              <span className="ml-2 text-destructive">
                Out by{" "}
                <MoneyText
                  amount={difference.startsWith("-") ? difference.slice(1) : difference}
                  currency={currency}
                />
              </span>
            )}
          </p>
        </div>
      </section>

      <FormActions
        align="start"
        submitLabel="Post entry"
        pending={post.isPending}
        cancelHref={orgPath(orgSlug, "/accounting/journal")}
      />
    </form>
  );
}

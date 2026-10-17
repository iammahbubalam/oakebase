"use client"; // form state and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { LocationOptions, soleChoiceId, type LocationChoice } from "@/components/patterns/location-options";
import { PageHeader } from "@/components/patterns/page-header";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { useOpenCount } from "../mutations";
import {
  OPEN_COUNT_ERROR_FIELDS,
  OPEN_COUNT_FORM_FIELDS,
  openCountFormDefaults,
  openCountFormSchema,
  type OpenCountFormValues,
} from "../schemas";

/**
 * Open a count of one place. By default the sheet starts with every product the books hold there, uncounted — the person
 * walks the shelves and types what is really there; the difference is never typed (it is counted minus what the books held).
 */
export function CountForm({
  organizationId,
  orgSlug,
  timeZone,
  places,
  prefillAt,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  /** The places this person may count (`COUNT` there), disabled with the reason where a place cannot hold stock. */
  places: LocationChoice[];
  /** The places where the person may also see the books (`ADJUST` there): only there can the sheet start from what the books hold. */
  prefillAt: readonly string[];
}) {
  const router = useRouter();
  const form = useForm<OpenCountFormValues>({
    resolver: zodResolver(openCountFormSchema),
    defaultValues: openCountFormDefaults(timeZone, soleChoiceId(places)),
  });
  const open = useOpenCount(organizationId, timeZone);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["countedAt"], timeZone },
    form,
    submit: open.mutateAsync,
    fields: OPEN_COUNT_FORM_FIELDS,
    errorFields: OPEN_COUNT_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(`${saved.countNo} opened`);
      router.push(orgPath(orgSlug, `/inventory/counts/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const place = useWatch({ control: form.control, name: "locationId" });
  // Listing what the books hold is book information (guide §6.3): without the right to adjust, the sheet starts empty and blind.
  const mayPrefill = place === "" ? prefillAt.length > 0 : prefillAt.includes(place);
  useEffect(() => {
    if (!mayPrefill) form.setValue("prefill", "NONE");
  }, [mayPrefill, form]);

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <PageHeader title="New stock count" description="Check a place's shelves against what the books say." />
      <form onSubmit={onSubmit} noValidate className="grid gap-4 rounded-lg border bg-card p-6 shadow-xs">
        <FormError error={formError} messages={messages} />
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField label="Place" required error={errors.locationId?.message}>
            {(field) => (
              <Select {...field} {...form.register("locationId")}>
                {places.length !== 1 && <option value="">Choose a place…</option>}
                <LocationOptions choices={places} />
              </Select>
            )}
          </FormField>
          <FormField
            label="Counted on"
            required
            description="When the shelf is being counted — what the books expected is read as of this moment."
            error={errors.countedAt?.message}
          >
            {(field) => <Input {...field} type="datetime-local" {...form.register("countedAt")} />}
          </FormField>
        </div>
        <fieldset className="grid gap-2">
          <legend className="mb-1 text-sm font-medium">Start the sheet with</legend>
          <label className="flex items-start gap-2 text-sm">
            <input
              type="radio"
              value="ALL_STOCKED"
              disabled={!mayPrefill}
              className="mt-1 size-4 accent-primary"
              {...form.register("prefill")}
            />
            <span>
              <span className="font-medium">Everything the books hold here</span>
              <span className="block text-xs text-muted-foreground">
                {mayPrefill
                  ? "Every product listed, not yet counted — fill in what you find."
                  : "Needs the right to see the books at this place — you can count with an empty sheet."}
              </span>
            </span>
          </label>
          <label className="flex items-start gap-2 text-sm">
            <input
              type="radio"
              value="NONE"
              className="mt-1 size-4 accent-primary"
              {...form.register("prefill")}
            />
            <span>
              <span className="font-medium">An empty sheet</span>
              <span className="block text-xs text-muted-foreground">
                Add only the products you are counting (a spot check).
              </span>
            </span>
          </label>
        </fieldset>
        <FormField
          label="Memo"
          description="Optional — why, or who is counting."
          error={errors.memo?.message}
        >
          {(field) => <Textarea {...field} rows={2} {...form.register("memo")} />}
        </FormField>
        <FormActions
          align="start"
          submitLabel="Open count"
          pending={open.isPending}
          cancelHref={orgPath(orgSlug, "/inventory/counts")}
        />
      </form>
    </div>
  );
}

"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useMemo } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { MONTHS, type CompanyDetails } from "../mappers";
import { useUpdateCompany } from "../mutations";
import { COMPANY_FORM_FIELDS, companyFormSchema, type CompanyFormValues } from "../schemas";

/** Every IANA timezone the browser knows, with the current one kept even if it is not listed. */
function timezones(current: string): string[] {
  const all = typeof Intl.supportedValuesOf === "function" ? Intl.supportedValuesOf("timeZone") : [];
  return all.includes(current) ? all : [current, ...all];
}

/** Edit the company details (W-035). Lives in a FormDialog; the code and currency never change. */
export function CompanyForm({ company, onDone }: { company: CompanyDetails; onDone: () => void }) {
  const router = useRouter();
  const zones = useMemo(() => timezones(company.timezone), [company.timezone]);
  const form = useForm<CompanyFormValues>({
    resolver: zodResolver(companyFormSchema),
    defaultValues: {
      name: company.name,
      legalName: company.legalName ?? "",
      bin: company.bin ?? "",
      fiscalYearStartMonth: String(company.fiscalYearStartMonth),
      timezone: company.timezone,
    },
  });
  const update = useUpdateCompany(company);
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: update.mutateAsync,
    fields: COMPANY_FORM_FIELDS,
    onSuccess: () => {
      toast.success("Company details saved");
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="the company details"
          actionLabel="Close and show the latest"
          onAction={() => {
            router.refresh();
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      <FormField
        label="Name"
        required
        description="How the company is called in the app."
        error={errors.name?.message}
      >
        {(field) => <Input {...field} autoFocus {...form.register("name")} />}
      </FormField>
      <FormField
        label="Legal name"
        description="As registered — printed on documents."
        error={errors.legalName?.message}
      >
        {(field) => <Input {...field} {...form.register("legalName")} />}
      </FormField>
      <FormField label="BIN" description="Business Identification Number (NBR)." error={errors.bin?.message}>
        {(field) => <Input {...field} className="font-mono" {...form.register("bin")} />}
      </FormField>
      <div className="grid gap-4 sm:grid-cols-2">
        <FormField label="Fiscal year starts" required error={errors.fiscalYearStartMonth?.message}>
          {(field) => (
            <Select {...field} {...form.register("fiscalYearStartMonth")}>
              {MONTHS.map((month, i) => (
                <option key={month} value={String(i + 1)}>
                  {month}
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField
          label="Timezone"
          required
          description="Every date is shown in it."
          error={errors.timezone?.message}
        >
          {(field) => (
            <Select {...field} {...form.register("timezone")}>
              {zones.map((zone) => (
                <option key={zone} value={zone}>
                  {zone}
                </option>
              ))}
            </Select>
          )}
        </FormField>
      </div>
      <FormActions submitLabel="Save" pending={update.isPending} onCancel={onDone} />
    </form>
  );
}

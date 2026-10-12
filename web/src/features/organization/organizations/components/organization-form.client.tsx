"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useMemo } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CodeInput } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { timezoneOptions } from "@/domain/timezones";
import { MONTHS } from "../../company/mappers";
import { useCreateOrganization } from "../mutations";
import {
  ORGANIZATION_ERROR_FIELDS,
  ORGANIZATION_FORM_FIELDS,
  organizationFormDefaults,
  organizationFormSchema,
  type OrganizationFormValues,
} from "../schemas";

/** Create a company. The code and the currency cannot change afterwards. Lives in a FormDialog. */
export function OrganizationForm({ onDone }: { onDone: () => void }) {
  const zones = useMemo(() => timezoneOptions("Asia/Dhaka"), []);
  const form = useForm<OrganizationFormValues>({
    resolver: zodResolver(organizationFormSchema),
    defaultValues: organizationFormDefaults(),
  });
  const create = useCreateOrganization();
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: ORGANIZATION_FORM_FIELDS,
    errorFields: ORGANIZATION_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(`${saved.name} created`);
      onDone();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />
      <div className="grid gap-4 sm:grid-cols-2">
        <FormField
          label="Code"
          required
          description="Short, in capitals. It is in the web address and never changes."
          error={errors.code?.message}
        >
          {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
        </FormField>
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} {...form.register("name")} />}
        </FormField>
      </div>
      <FormField
        label="Legal name"
        description="As registered — printed on documents."
        error={errors.legalName?.message}
      >
        {(field) => <Input {...field} {...form.register("legalName")} />}
      </FormField>
      <div className="grid gap-4 sm:grid-cols-2">
        <FormField
          label="BIN"
          description="Business Identification Number (NBR)."
          error={errors.bin?.message}
        >
          {(field) => <Input {...field} className="font-mono" {...form.register("bin")} />}
        </FormField>
        <FormField
          label="Currency"
          required
          description="Of the books. Cannot be changed later."
          error={errors.baseCurrency?.message}
        >
          {(field) => (
            <Input
              {...field}
              className="font-mono uppercase"
              maxLength={3}
              {...form.register("baseCurrency")}
            />
          )}
        </FormField>
      </div>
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
      <FormActions submitLabel="Create company" pending={create.isPending} onCancel={onDone} />
    </form>
  );
}

import type { UseFormReturn } from "react-hook-form";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";

/** The values a contact form edits — the same for a customer and a supplier. */
export interface ContactFieldValues {
  name: string;
  designation: string;
  phone: string;
  email: string;
  primary: boolean;
}

/** The fields of a contact dialog, shared by the customer and supplier forms (`owner`: "customer" / "supplier"). */
export function ContactFields({ form, owner }: { form: UseFormReturn<ContactFieldValues>; owner: string }) {
  const { errors } = form.formState;
  return (
    <>
      <FormField label="Name" required error={errors.name?.message}>
        {(field) => <Input {...field} autoFocus {...form.register("name")} />}
      </FormField>

      <FormField label="Designation" error={errors.designation?.message}>
        {(field) => <Input {...field} {...form.register("designation")} />}
      </FormField>

      <div className="grid gap-4 sm:grid-cols-2">
        <FormField label="Phone" description="6 to 15 digits." error={errors.phone?.message}>
          {(field) => <Input {...field} type="tel" autoComplete="off" {...form.register("phone")} />}
        </FormField>

        <FormField label="Email" error={errors.email?.message}>
          {(field) => <Input {...field} type="email" {...form.register("email")} />}
        </FormField>
      </div>

      <CheckboxField
        label="Primary contact"
        hint={`Designated primary point of contact for this ${owner}.`}
        {...form.register("primary")}
      />
    </>
  );
}

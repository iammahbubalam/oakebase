import type { UseFormReturn } from "react-hook-form";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";

/** The values an address form edits — the same for a customer and a supplier. */
export interface AddressFieldValues {
  addressType: "BILLING" | "SHIPPING" | "REGISTERED" | "OTHER";
  line1: string;
  line2: string;
  city: string;
  district: string;
  postalCode: string;
  isDefault: boolean;
}

/**
 * The fields of an address dialog, shared by the customer and supplier forms (their wording differs only in
 * `owner`: "customer" / "supplier"). The caller owns the form, the submit and the dialog.
 */
export function AddressFields<V extends AddressFieldValues>({
  form: callerForm,
  owner,
  typeLabels,
  editing,
}: {
  /** The caller's form may hold more than the address (a customer's new address also carries its place on the map). */
  form: UseFormReturn<V>;
  owner: string;
  typeLabels: Record<string, string>;
  editing: boolean;
}) {
  // Only the address fields are read and registered here; the form's other fields are the caller's own.
  const form = callerForm as unknown as UseFormReturn<AddressFieldValues>;
  const { errors } = form.formState;
  return (
    <>
      <FormField label="Address type" required error={errors.addressType?.message}>
        {(field) => (
          <Select {...field} autoFocus={!editing} {...form.register("addressType")}>
            {Object.entries(typeLabels).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
        )}
      </FormField>

      <FormField label="Line 1" error={errors.line1?.message}>
        {(field) => <Input {...field} autoFocus={editing} {...form.register("line1")} />}
      </FormField>

      <FormField label="Line 2" error={errors.line2?.message}>
        {(field) => <Input {...field} {...form.register("line2")} />}
      </FormField>

      <div className="grid gap-4 sm:grid-cols-2">
        <FormField label="City" error={errors.city?.message}>
          {(field) => <Input {...field} {...form.register("city")} />}
        </FormField>
        <FormField label="District" error={errors.district?.message}>
          {(field) => <Input {...field} {...form.register("district")} />}
        </FormField>
      </div>

      <FormField label="Postal code" error={errors.postalCode?.message}>
        {(field) => <Input {...field} className="font-mono sm:w-48" {...form.register("postalCode")} />}
      </FormField>

      <CheckboxField
        label="Default address"
        hint={`Used as the default address for this ${owner}.`}
        {...form.register("isDefault")}
      />
    </>
  );
}

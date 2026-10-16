"use client"; // form state, validation and submit; the type chosen decides which switches start on

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useMemo } from "react";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { LocationOptions } from "@/components/patterns/location-options";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { capabilityLabel, capabilityOptions } from "../../capabilities";
import { useCreateLocation, useUpdateLocation } from "../mutations";
import {
  LOCATION_ERROR_FIELDS,
  LOCATION_FORM_FIELDS,
  NEW_UNIT,
  locationFormDefaults,
  locationFormSchema,
  locationToFormValues,
  newLocationFormSchema,
  type LocationFormValues,
} from "../schemas";
import type { LocationFormContext, ManagedLocation } from "../screen";

/**
 * Create a place, or change one. A place's own manager changes only its name and contact; where it sits, what kind it is and what
 * it can do belong to whoever manages what *contains* it (guide §3.10) — so for anyone else those parts are shown, not editable,
 * and the request carries them unchanged (a `PUT` replaces the whole record).
 */
export function LocationForm({
  context,
  place,
  onDone,
}: {
  context: LocationFormContext;
  /** Given: change this place. Missing: create one. */
  place?: ManagedLocation;
  onDone: () => void;
}) {
  const router = useRouter();
  const editing = place !== undefined;
  const structural = !editing || place.canManageStructure;
  const form = useForm<LocationFormValues>({
    resolver: zodResolver(editing ? locationFormSchema : newLocationFormSchema()),
    defaultValues: editing ? locationToFormValues(place) : locationFormDefaults(context.types),
  });
  const create = useCreateLocation(context.organizationId);
  const update = useUpdateLocation(context.organizationId, place ?? { id: "", version: 0 });
  const mutation = editing ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: LOCATION_FORM_FIELDS,
    errorFields: LOCATION_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(editing ? `${saved.name} saved` : `${saved.name} created`);
      onDone();
    },
  });
  const { errors } = form.formState;
  const operatedBy = useWatch({ control: form.control, name: "operatedBy" });

  // Not itself, nor anything inside it: that would be a loop (`LOCATION.PARENT_LOOP`).
  const parents = useMemo(() => {
    const excluded = new Set<string>(place ? [place.id, ...place.descendantIds] : []);
    return context.parents.filter((p) => !excluded.has(p.id));
  }, [context.parents, place]);
  const switches = useMemo(() => capabilityOptions(place?.capabilities), [place]);
  const typeKnown = !place?.typeId || context.types.some((t) => t.id === place.typeId);

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-5">
      {stale && (
        <StaleBanner
          what="this place"
          actionLabel="Close and show the latest"
          onAction={() => {
            router.refresh();
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />

      <fieldset className="grid gap-4 sm:grid-cols-2">
        <legend className="sr-only">Details</legend>
        {editing ? (
          <FixedCode code={place.code} note="Quoted on documents, so it never changes." />
        ) : (
          <FormField
            label="Code"
            required
            description="Short, in capitals. Documents quote it and it never changes."
            error={errors.code?.message}
          >
            {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
          </FormField>
        )}
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} autoFocus={editing} {...form.register("name")} />}
        </FormField>
      </fieldset>

      {structural ? (
        <>
          <fieldset className="grid gap-4 sm:grid-cols-2">
            <legend className="sr-only">Kind and position</legend>
            <FormField
              label="Type"
              required
              description={
                editing
                  ? undefined
                  : "What kind of place it is. A new place starts with the abilities of its type."
              }
              error={errors.locationTypeId?.message}
            >
              {(field) => (
                <Select
                  {...field}
                  {...form.register("locationTypeId", {
                    onChange: (event) => {
                      if (editing) return;
                      const type = context.types.find((t) => t.id === event.target.value);
                      if (type) form.setValue("capabilities", [...type.capabilities], { shouldDirty: true });
                    },
                  })}
                >
                  {context.types.length !== 1 && <option value="">Choose a type…</option>}
                  {!typeKnown && place && (
                    <option value={place.typeId ?? ""}>
                      {place.typeName ?? place.typeCode ?? "Unavailable type"}
                    </option>
                  )}
                  {context.types.map((t) => (
                    <option key={t.id} value={t.id}>
                      {t.name}
                    </option>
                  ))}
                </Select>
              )}
            </FormField>
            <FormField
              label="Inside"
              description="Put it inside another place (a back room inside a shop), or leave it at the top."
              error={errors.parentLocationId?.message}
            >
              {(field) => (
                <Select {...field} {...form.register("parentLocationId")}>
                  {(context.canTopLevel || !place?.parentLocationId) && (
                    <option value="">— Top level —</option>
                  )}
                  <LocationOptions choices={parents} />
                </Select>
              )}
            </FormField>
            <FormField
              label="Responsible org unit"
              description="Who answers for it. Left empty, it takes the unit of the place it is inside."
              error={errors.operatedBy?.message}
              className="grid gap-1.5 sm:col-span-2"
            >
              {(field) => (
                <Select {...field} {...form.register("operatedBy")}>
                  <option value="">— Same as where it sits —</option>
                  <LocationOptions choices={context.orgUnits} />
                  {!editing && <option value={NEW_UNIT}>+ Create a new org unit for it…</option>}
                </Select>
              )}
            </FormField>
            {operatedBy === NEW_UNIT && (
              <>
                <FormField
                  label="Unit kind"
                  required
                  description="Your own word: Branch, Area, Depot…"
                  error={errors.newUnitKind?.message}
                >
                  {(field) => <Input {...field} {...form.register("newUnitKind")} />}
                </FormField>
                <FormField label="Unit code" required error={errors.newUnitCode?.message}>
                  {(field) => <CodeInput {...field} {...form.register("newUnitCode")} />}
                </FormField>
                <FormField
                  label="Unit name"
                  required
                  error={errors.newUnitName?.message}
                  className="grid gap-1.5 sm:col-span-2"
                >
                  {(field) => <Input {...field} {...form.register("newUnitName")} />}
                </FormField>
              </>
            )}
          </fieldset>

          <fieldset className="grid gap-3">
            <legend className="mb-1 text-sm font-medium">What it can do</legend>
            {switches.map((option) => (
              <CheckboxField
                key={option.code}
                label={option.label}
                hint={option.hint}
                value={option.code}
                {...form.register("capabilities")}
              />
            ))}
            <p className="text-xs text-muted-foreground">
              Anyone can still send stock out of a place; these decide where documents may start.
            </p>
          </fieldset>
        </>
      ) : (
        place && (
          <dl className="grid gap-x-6 gap-y-1 rounded-lg border bg-muted/30 p-3 text-sm sm:grid-cols-2">
            <dt className="text-muted-foreground">Type</dt>
            <dd>{place.typeName ?? "—"}</dd>
            <dt className="text-muted-foreground">Inside</dt>
            <dd>{place.parentLabel ?? "Top level"}</dd>
            <dt className="text-muted-foreground">Responsible org unit</dt>
            <dd>{place.orgUnitName ?? "—"}</dd>
            <dt className="text-muted-foreground">Can do</dt>
            <dd>
              {place.capabilities.length ? place.capabilities.map(capabilityLabel).join(", ") : "Nothing yet"}
            </dd>
            <dd className="text-xs text-muted-foreground sm:col-span-2">
              Only someone who manages what contains this place can change where it sits or what it can do.
            </dd>
          </dl>
        )
      )}

      <fieldset className="grid gap-4 sm:grid-cols-2">
        <legend className="mb-1 text-sm font-medium sm:col-span-2">Address and contact</legend>
        <FormField label="Street" error={errors.line1?.message}>
          {(field) => <Input {...field} {...form.register("line1")} />}
        </FormField>
        <FormField label="Street (continued)" error={errors.line2?.message}>
          {(field) => <Input {...field} {...form.register("line2")} />}
        </FormField>
        <FormField label="City" error={errors.city?.message}>
          {(field) => <Input {...field} {...form.register("city")} />}
        </FormField>
        <FormField label="District" error={errors.district?.message}>
          {(field) => <Input {...field} {...form.register("district")} />}
        </FormField>
        <FormField label="Postal code" error={errors.postalCode?.message}>
          {(field) => <Input {...field} {...form.register("postalCode")} />}
        </FormField>
        <FormField label="Country" error={errors.country?.message}>
          {(field) => <Input {...field} {...form.register("country")} />}
        </FormField>
        <FormField label="Phone" error={errors.phone?.message}>
          {(field) => <Input {...field} type="tel" {...form.register("phone")} />}
        </FormField>
        <FormField label="Email" error={errors.email?.message}>
          {(field) => <Input {...field} type="email" {...form.register("email")} />}
        </FormField>
      </fieldset>

      <FormActions
        submitLabel={editing ? "Save" : "Create location"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}

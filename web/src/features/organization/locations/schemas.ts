import * as z from "zod/mini";
import { optionalEmail, optionalText, orNone, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE, normalizeCode } from "@/domain/code";
import type { components } from "@/generated/schema";
import { isKnownCapability } from "../capabilities";
import type { LocationRow } from "./mappers";

type CreateLocationRequest = components["schemas"]["CreateLocationRequest"];
type UpdateLocationRequest = components["schemas"]["UpdateLocationRequest"];

/** The "operated by" choice that means "make a new org unit for this place". */
export const NEW_UNIT = "__new__";

const addressPart = () => optionalText(200);

/** The backend's `Code` rules (`domain/code.ts`) as one message, or `null` when the code is fine. */
function codeProblem(value: string): string | null {
  const code = value.trim();
  if (!code) return "Enter a code.";
  if (code.length > CODE_MAX_LENGTH) return `At most ${CODE_MAX_LENGTH} characters.`;
  return CODE_PATTERN.test(code) ? null : CODE_RULE_MESSAGE;
}

/** Mirrors `CreateLocationRequest` / `UpdateLocationRequest`. The code is checked only for a new place (it never changes). */
export const locationFormSchema = z
  .object({
    code: z.string(),
    name: requiredText(200, "Enter a name."),
    locationTypeId: z.string().check(z.minLength(1, "Choose a type.")),
    /** "" = at the top level. */
    parentLocationId: z.string(),
    /** "" = takes its container's unit · an org unit id · {@link NEW_UNIT}. */
    operatedBy: z.string(),
    newUnitKind: optionalText(30),
    newUnitCode: z.string(),
    newUnitName: optionalText(200),
    capabilities: z.array(z.string()),
    line1: addressPart(),
    line2: addressPart(),
    city: addressPart(),
    district: addressPart(),
    postalCode: addressPart(),
    country: addressPart(),
    phone: optionalText(50),
    email: optionalEmail(200),
  })
  .check((ctx) => {
    const v = ctx.value;
    if (v.operatedBy !== NEW_UNIT) return;
    const fail = (path: string, message: string) =>
      ctx.issues.push({ code: "custom", message, input: v, path: [path] });
    if (!v.newUnitKind.trim()) fail("newUnitKind", "Say what kind of unit it is, for example Branch.");
    const problem = codeProblem(v.newUnitCode);
    if (problem) fail("newUnitCode", problem);
    if (!v.newUnitName.trim()) fail("newUnitName", "Enter the unit's name.");
  });

export type LocationFormValues = z.infer<typeof locationFormSchema>;

/** The form for a NEW place also needs its code. */
export function newLocationFormSchema() {
  return locationFormSchema.check((ctx) => {
    const message = codeProblem(ctx.value.code);
    if (message) ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["code"] });
  });
}

export const LOCATION_FORM_FIELDS = [
  "code",
  "name",
  "locationTypeId",
  "parentLocationId",
  "operatedBy",
  "newUnitKind",
  "newUnitCode",
  "newUnitName",
  "capabilities",
  "line1",
  "line2",
  "city",
  "district",
  "postalCode",
  "country",
  "phone",
  "email",
] as const;

export const LOCATION_ERROR_FIELDS: Record<string, FieldErrorRule<LocationFormValues>> = {
  "LOCATION.CODE_TAKEN": { field: "code", message: "Another location here already uses this code." },
  "LOCATION.PARENT_LOOP": {
    field: "parentLocationId",
    message: "A place can't be put inside itself or inside one of its own sub-places.",
  },
  "LOCATION.PARENT_INACTIVE": {
    field: "parentLocationId",
    message: "That place is archived. Activate it first, or choose another.",
  },
  "LOCATION.TOO_DEEP": {
    field: "parentLocationId",
    message:
      "Places can be nested at most 12 levels deep, counting what is inside this one. Choose a parent closer to the top.",
  },
  "LOCATION.NOT_FOUND": {
    field: "parentLocationId",
    message: "That place was not found, or is not available to you. Choose another.",
  },
  "ORG_UNIT.INACTIVE": {
    field: "operatedBy",
    message: "That org unit is archived. Activate it first, or choose another.",
  },
  "ORG_UNIT.CODE_TAKEN": { field: "newUnitCode", message: "Another org unit here already uses this code." },
  "ORG_UNIT.NOT_FOUND": {
    field: "operatedBy",
    message: "That org unit was not found, or is not available to you. Choose another.",
  },
  "LOCATION_TYPE.NOT_FOUND": {
    field: "locationTypeId",
    message: "That type is not available. Choose another.",
  },
};

/** A fresh form for a new place; with exactly one type to choose, it is chosen and its switches are on. */
export function locationFormDefaults(
  types: readonly { id: string; capabilities: readonly string[] }[],
  parentLocationId = "",
): LocationFormValues {
  const only = types.length === 1 ? types[0] : undefined;
  return {
    code: "",
    name: "",
    locationTypeId: only?.id ?? "",
    parentLocationId,
    operatedBy: "",
    newUnitKind: "",
    newUnitCode: "",
    newUnitName: "",
    capabilities: [...(only?.capabilities ?? [])],
    line1: "",
    line2: "",
    city: "",
    district: "",
    postalCode: "",
    country: "",
    phone: "",
    email: "",
  };
}

/** An existing place as form values (a `PUT` replaces the whole record, so every field starts as it is). */
export function locationToFormValues(row: LocationRow): LocationFormValues {
  return {
    code: row.code,
    name: row.name,
    locationTypeId: row.typeId ?? "",
    parentLocationId: row.parentLocationId ?? "",
    operatedBy: row.operatedByOrgUnitId ?? "",
    newUnitKind: "",
    newUnitCode: "",
    newUnitName: "",
    capabilities: [...row.capabilities],
    line1: row.address.line1 ?? "",
    line2: row.address.line2 ?? "",
    city: row.address.city ?? "",
    district: row.address.district ?? "",
    postalCode: row.address.postalCode ?? "",
    country: row.address.country ?? "",
    phone: row.phone ?? "",
    email: row.email ?? "",
  };
}

const capabilitiesOf = (values: LocationFormValues) => values.capabilities.filter(isKnownCapability);

const addressOf = (values: LocationFormValues) => ({
  line1: orNone(values.line1) ?? null,
  line2: orNone(values.line2) ?? null,
  city: orNone(values.city) ?? null,
  district: orNone(values.district) ?? null,
  postalCode: orNone(values.postalCode) ?? null,
  country: orNone(values.country) ?? null,
});

export function toCreateLocationRequest(
  values: LocationFormValues,
  organizationId: string,
): EveryField<CreateLocationRequest> {
  const makingUnit = values.operatedBy === NEW_UNIT;
  return {
    organizationId,
    code: normalizeCode(values.code),
    name: values.name.trim(),
    parentLocationId: orNone(values.parentLocationId),
    locationTypeId: values.locationTypeId,
    // One choice or the other, never both (`LOCATION.ONE_ORG_UNIT_CHOICE`).
    operatedByOrgUnitId: makingUnit ? undefined : orNone(values.operatedBy),
    newOrgUnit: makingUnit
      ? {
          kind: values.newUnitKind.trim().toUpperCase(),
          code: normalizeCode(values.newUnitCode),
          name: values.newUnitName.trim(),
          parentOrgUnitId: undefined,
        }
      : undefined,
    capabilities: capabilitiesOf(values),
    address: addressOf(values),
    phone: orNone(values.phone),
    email: orNone(values.email),
  };
}

export function toUpdateLocationRequest(values: LocationFormValues): EveryField<UpdateLocationRequest> {
  return {
    name: values.name.trim(),
    address: addressOf(values),
    phone: orNone(values.phone),
    email: orNone(values.email),
    parentLocationId: orNone(values.parentLocationId),
    locationTypeId: values.locationTypeId,
    operatedByOrgUnitId: orNone(values.operatedBy),
    capabilities: capabilitiesOf(values),
  };
}

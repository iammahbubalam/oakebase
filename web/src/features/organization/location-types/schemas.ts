import * as z from "zod/mini";
import { requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE, normalizeCode } from "@/domain/code";
import type { components } from "@/generated/schema";
import { isKnownCapability } from "../capabilities";
import type { LocationTypeRow } from "./mappers";

type CreateLocationTypeRequest = components["schemas"]["CreateLocationTypeRequest"];
type UpdateLocationTypeRequest = components["schemas"]["UpdateLocationTypeRequest"];

export const locationTypeFormSchema = z.object({
  code: z.string(),
  name: requiredText(100, "Enter a name."),
  capabilities: z.array(z.string()),
});

export type LocationTypeFormValues = z.infer<typeof locationTypeFormSchema>;

/** The form for a NEW type also needs its code (it never changes). */
export function newLocationTypeFormSchema() {
  return locationTypeFormSchema.check((ctx) => {
    const code = ctx.value.code.trim();
    const message = !code
      ? "Enter a code."
      : code.length > CODE_MAX_LENGTH
        ? `At most ${CODE_MAX_LENGTH} characters.`
        : CODE_PATTERN.test(code)
          ? null
          : CODE_RULE_MESSAGE;
    if (message) ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["code"] });
  });
}

export const LOCATION_TYPE_FORM_FIELDS = ["code", "name", "capabilities"] as const;

export const LOCATION_TYPE_ERROR_FIELDS: Record<string, FieldErrorRule<LocationTypeFormValues>> = {
  "LOCATION_TYPE.CODE_TAKEN": {
    field: "code",
    message: "A built-in type or another type of this company already uses this code.",
  },
};

export function locationTypeFormDefaults(): LocationTypeFormValues {
  return { code: "", name: "", capabilities: [] };
}

export function locationTypeToFormValues(type: LocationTypeRow): LocationTypeFormValues {
  return { code: type.code, name: type.name, capabilities: [...type.capabilities] };
}

export function toCreateLocationTypeRequest(
  values: LocationTypeFormValues,
  organizationId: string,
): EveryField<CreateLocationTypeRequest> {
  return {
    organizationId,
    code: normalizeCode(values.code),
    name: values.name.trim(),
    capabilities: values.capabilities.filter(isKnownCapability),
  };
}

export function toUpdateLocationTypeRequest(
  values: LocationTypeFormValues,
): EveryField<UpdateLocationTypeRequest> {
  return { name: values.name.trim(), capabilities: values.capabilities.filter(isKnownCapability) };
}

import * as z from "zod/mini";
import { orNone, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE, normalizeCode } from "@/domain/code";
import type { components } from "@/generated/schema";
import { kindLabel, type OrgUnitRow } from "./mappers";

type CreateOrgUnitRequest = components["schemas"]["CreateOrgUnitRequest"];
type UpdateOrgUnitRequest = components["schemas"]["UpdateOrgUnitRequest"];

/** The words a business commonly uses for its levels; the field accepts any word (`kind` is the business's own). */
export const KIND_SUGGESTIONS = ["Region", "Area", "Branch", "Department", "Team"] as const;

export const orgUnitFormSchema = z.object({
  code: z.string(),
  name: requiredText(200, "Enter a name."),
  kind: z
    .string()
    .check(
      z.trim(),
      z.minLength(1, "Say what kind of unit it is, for example Branch."),
      z.maxLength(30, "At most 30 characters."),
    ),
  /** "" = top level. */
  parentOrgUnitId: z.string(),
});

export type OrgUnitFormValues = z.infer<typeof orgUnitFormSchema>;

/** The form for a NEW unit also needs its code (it never changes). */
export function newOrgUnitFormSchema() {
  return orgUnitFormSchema.check((ctx) => {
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

export const ORG_UNIT_FORM_FIELDS = ["code", "name", "kind", "parentOrgUnitId"] as const;

export const ORG_UNIT_ERROR_FIELDS: Record<string, FieldErrorRule<OrgUnitFormValues>> = {
  "ORG_UNIT.CODE_TAKEN": { field: "code", message: "Another org unit here already uses this code." },
  "ORG_UNIT.PARENT_LOOP": {
    field: "parentOrgUnitId",
    message: "A unit can't be put inside itself or inside one of its own sub-units.",
  },
  "ORG_UNIT.INACTIVE": {
    field: "parentOrgUnitId",
    message: "That unit is archived. Activate it first, or choose another.",
  },
  "ORG_UNIT.TOO_DEEP": {
    field: "parentOrgUnitId",
    message:
      "Units can be nested at most 12 levels deep, counting what is inside this one. Choose a parent closer to the top.",
  },
  "ORG_UNIT.NOT_FOUND": {
    field: "parentOrgUnitId",
    message: "That unit was not found, or is not available to you. Choose another.",
  },
};

export function orgUnitFormDefaults(parentOrgUnitId = ""): OrgUnitFormValues {
  return { code: "", name: "", kind: "", parentOrgUnitId };
}

export function orgUnitToFormValues(unit: OrgUnitRow): OrgUnitFormValues {
  return {
    code: unit.code,
    name: unit.name,
    kind: kindLabel(unit.kind),
    parentOrgUnitId: unit.parentOrgUnitId ?? "",
  };
}

export function toCreateOrgUnitRequest(
  values: OrgUnitFormValues,
  organizationId: string,
): EveryField<CreateOrgUnitRequest> {
  return {
    organizationId,
    code: normalizeCode(values.code),
    kind: values.kind.trim().toUpperCase(),
    name: values.name.trim(),
    parentOrgUnitId: orNone(values.parentOrgUnitId),
  };
}

export function toUpdateOrgUnitRequest(values: OrgUnitFormValues): EveryField<UpdateOrgUnitRequest> {
  return {
    kind: values.kind.trim().toUpperCase(),
    name: values.name.trim(),
    parentOrgUnitId: orNone(values.parentOrgUnitId),
  };
}

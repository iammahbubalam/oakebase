import * as z from "zod/mini";
import { codeField, optionalText, orNone, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { normalizeCode } from "@/domain/code";
import type { components } from "@/generated/schema";

type CreateBatchRequest = components["schemas"]["CreateBatchRequest"];

export const batchFormSchema = z
  .object({
    batchNo: codeField(),
    manufacturedOn: optionalText(20),
    expiresOn: optionalText(20),
  })
  .check(
    z.refine((v) => {
      if (v.manufacturedOn && v.expiresOn) {
        return v.expiresOn >= v.manufacturedOn;
      }
      return true;
    }, "Expiry date must be on or after manufacture date."),
  );

export type BatchFormValues = z.infer<typeof batchFormSchema>;

export const BATCH_FORM_FIELDS = ["batchNo", "manufacturedOn", "expiresOn"] as const;

export const BATCH_ERROR_FIELDS: Record<string, FieldErrorRule<BatchFormValues>> = {
  "INVENTORY.BATCH_NO_TAKEN": {
    field: "batchNo",
    message: "Another batch for this product already uses this number.",
  },
};

export function batchFormDefaults(): BatchFormValues {
  return {
    batchNo: "",
    manufacturedOn: "",
    expiresOn: "",
  };
}

export function toCreateBatchRequest(
  values: BatchFormValues,
  productId: string,
): EveryField<CreateBatchRequest> {
  return {
    productId,
    batchNo: normalizeCode(values.batchNo),
    manufacturedOn: orNone(values.manufacturedOn),
    expiresOn: orNone(values.expiresOn),
  };
}

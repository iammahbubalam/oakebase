import { useEffect, useRef, useState } from "react";
import type { FieldValues, Path, UseFormReturn } from "react-hook-form";
import { isApiError, type ErrorSnapshot } from "@/data/api/errors";
import { applyBackendFieldErrors } from "@/data/api/field-errors";
import { nowLocalInput } from "@/domain/datetime";

/** A backend business-rule code that belongs to one field of this form, with the catalog's wording. */
/** `message` absent = say what the server said (its sentence already names the rule, e.g. a weak password). */
export type FieldErrorRule<V extends FieldValues> = { field: Path<V>; message?: string };

export type SubmitFormOptions<V extends FieldValues, R> = {
  form: UseFormReturn<V>;
  /** The save — usually `mutation.mutateAsync`. Rejects with an ApiError on failure. */
  submit: (values: V) => Promise<R>;
  /** The form's fields: backend field errors (`details[].field`) are placed only on these. */
  fields: readonly Path<V>[];
  /** Codes such as `CATALOG.CATEGORY_CODE_TAKEN` (409, no field) that still belong to a field. */
  errorFields?: Record<string, FieldErrorRule<V>>;
  onSuccess?: (result: R) => void;
  /**
   * Date-and-time fields that default to "now" when the form opens (audit M-5): a counter screen opened at 09:00 must not record
   * its 12:30 sale as 09:00. When the person pressed Save and never changed such a field, it is set to the moment of the press
   * (in the organization's clock) before the form is validated and sent; a field they edited is theirs and is left alone.
   */
  stampNow?: { fields: readonly Path<V>[]; timeZone: string | null };
};

export type SubmitFormState = {
  /** Pass to `<form onSubmit>`: validates, then saves. */
  onSubmit: (event?: React.BaseSyntheticEvent) => Promise<void>;
  /** For `<FormError error>`: what the failure means, when it belongs to no field. */
  formError: ErrorSnapshot | unknown | null;
  /** Backend messages about fields this form does not have. */
  messages: string[];
  /** Someone else saved this record since it was opened (412): show the stale banner. */
  stale: boolean;
};

/**
 * The one submit lifecycle every form uses (rules E2, H5, G5): clear the previous outcome, save,
 * and route a failure to where the user can act on it —
 * 1. a stale version (412) → `stale` (the input is kept; the banner offers the latest);
 * 2. a known business code → that field, focused;
 * 3. `details[].field` → those fields, the first focused; the rest → `messages`;
 * 4. anything else → `formError` (category message + reference via `describe()`).
 * The form keeps every value the user typed in all four cases. While a save is running a second submit (a
 * double click, Enter pressed twice) is ignored: the button only disables after React re-renders, and a second
 * request would be a second attempt at the same intent.
 */
export function useSubmitForm<V extends FieldValues, R>({
  form,
  submit,
  fields,
  errorFields = {},
  onSuccess,
  stampNow,
}: SubmitFormOptions<V, R>): SubmitFormState {
  const [formError, setFormError] = useState<unknown>(null);
  const [messages, setMessages] = useState<string[]>([]);
  const [stale, setStale] = useState(false);
  const saving = useRef(false);
  // What each "now" field held when the form opened: still holding it at Save means nobody changed it.
  const opened = useRef<Map<string, unknown>>(new Map());
  // Read again after a save that leaves the form open (it is then reset for the next entry), so the next entry has its own clock.
  const [entry, setEntry] = useState(0);
  // The fields are keyed by name, not by the array (a new literal every render), or the clock would restart on every render.
  const stampKey = stampNow?.fields.join("|") ?? "";
  useEffect(() => {
    opened.current = new Map(
      (stampKey ? stampKey.split("|") : []).map((field) => [field, form.getValues(field as Path<V>)]),
    );
  }, [entry, stampKey, form]);

  // `handleSubmit` is called inside the event handler, so the in-flight ref is only read when the user submits.
  const onSubmit: SubmitFormState["onSubmit"] = (event) => {
    if (stampNow && !saving.current) {
      for (const field of stampNow.fields) {
        if (form.getValues(field) === opened.current?.get(field)) {
          const now = nowLocalInput(stampNow.timeZone);
          form.setValue(field, now as never);
          // Stamped once for this intent: a second press after a failure must send the same body under the same
          // Idempotency-Key, so the moment is not taken again.
          opened.current?.delete(field);
        }
      }
    }
    return form.handleSubmit(async (values) => {
      if (saving.current) return;
      saving.current = true;
      setFormError(null);
      setMessages([]);
      setStale(false);
      try {
        const result = await submit(values);
        setEntry((n) => n + 1); // a form that stays (reset for the next entry) starts its clock again
        onSuccess?.(result);
      } catch (error) {
        if (!isApiError(error)) return setFormError(error);
        if (error.category === "stale") return setStale(true);
        const known = errorFields[error.code];
        if (known) {
          form.setError(
            known.field,
            { type: "server", message: known.message ?? error.message },
            { shouldFocus: true },
          );
          return;
        }
        if (error.hasFieldErrors) {
          const rest = applyBackendFieldErrors(form.setError, error.details, fields);
          if (rest.length === 0) return;
          setMessages(rest);
        }
        setFormError(error.toSnapshot());
      } finally {
        saving.current = false;
      }
    })(event);
  };

  return { onSubmit, formError, messages, stale };
}

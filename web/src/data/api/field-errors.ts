import type { ErrorDetail } from "./errors";

type FieldError = { type: string; message: string };

/**
 * react-hook-form's `setError`. Taken as `(name: never, …)` so any form's `setError` fits (its
 * `name` is a union of that form's paths); it is called with paths checked against `formFields`.
 */
type SetError = (name: never, error: FieldError, options?: { shouldFocus: boolean }) => void;
type SetErrorByPath = (name: string, error: FieldError, options?: { shouldFocus: boolean }) => void;

/**
 * The backend's field path in the form's notation: `lines[0].quantity` → `lines.0.quantity`.
 */
export function toFormPath(backendField: string): string {
  return backendField.replace(/\[(\d+)\]/g, ".$1");
}

/**
 * Puts the backend's field errors (`details[].field`) under the fields they belong to (rule H5 —
 * the backend is the authority), the first one per field, focusing the first. Errors about fields
 * the form does not have (or about no field) are returned for the form-level error area.
 */
export function applyBackendFieldErrors(
  setError: SetError,
  details: readonly ErrorDetail[],
  formFields: readonly string[],
): string[] {
  const unplaced: string[] = [];
  const placed = new Set<string>();
  for (const detail of details) {
    const path = detail.field ? toFormPath(detail.field) : null;
    const root = path?.split(".")[0];
    if (!path || !root || !formFields.includes(root)) {
      unplaced.push(detail.field ? `${detail.field}: ${detail.issue}` : detail.issue);
      continue;
    }
    if (placed.has(path)) continue;
    (setError as SetErrorByPath)(
      path,
      { type: "server", message: sentence(detail.issue) },
      { shouldFocus: placed.size === 0 },
    );
    placed.add(path);
  }
  return unplaced;
}

/** Bean Validation says "must not be blank"; a field message reads better as "Must not be blank." */
function sentence(issue: string): string {
  const text = issue.trim();
  if (!text) return text;
  const capital = text.charAt(0).toUpperCase() + text.slice(1);
  return /[.!?]$/.test(capital) ? capital : `${capital}.`;
}

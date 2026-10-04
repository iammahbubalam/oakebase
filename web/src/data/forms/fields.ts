import * as z from "zod/mini";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE } from "@/domain/code";

/**
 * The field schemas every form is built from (`zod/mini`, ADR-019), so a rule and its message exist
 * once. They mirror the backend's Bean Validation; the backend stays the authority (rule H5).
 */

/** A business code — the backend's `Code` type (`domain/code.ts`). */
export function codeField() {
  return z
    .string()
    .check(
      z.trim(),
      z.minLength(1, "Enter a code."),
      z.maxLength(CODE_MAX_LENGTH, `At most ${CODE_MAX_LENGTH} characters.`),
      z.regex(CODE_PATTERN, CODE_RULE_MESSAGE),
    );
}

/** Required text, trimmed: `@NotBlank @Size(max)`. */
export function requiredText(max: number, emptyMessage: string) {
  return z
    .string()
    .check(z.trim(), z.minLength(1, emptyMessage), z.maxLength(max, `At most ${max} characters.`));
}

/** Optional text (empty means "none"): `@Size(max)`. */
export function optionalText(max: number) {
  return z.string().check(z.maxLength(max, `At most ${max} characters.`));
}

/** An optional email address. */
export function optionalEmail(max = 200) {
  return z.string().check(
    z.maxLength(max, `At most ${max} characters.`),
    z.refine(
      (v) => v.trim() === "" || /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v.trim()),
      "An email address, e.g. name@example.com.",
    ),
  );
}

/** Empty input → `undefined` (the request leaves the field out = "none"). */
export function orNone(value: string): string | undefined {
  return value.trim() || undefined;
}

/**
 * A request body that must name **every** field of `T` (values may be `undefined` = "none") — for
 * `PUT`s, which replace the whole record: forgetting a field is a compile error, not cleared data
 * (rule W3).
 */
export type EveryField<T> = { [K in keyof Required<T>]: T[K] };

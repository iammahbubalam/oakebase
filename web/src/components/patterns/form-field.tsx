import { useId } from "react";
import { Label } from "@/components/ui/label";

/** What the control inside a field receives: its id and the accessibility wiring. */
export type FieldControlProps = {
  id: string;
  "aria-invalid": boolean;
  "aria-describedby": string | undefined;
  "aria-required": boolean | undefined;
};

/**
 * One labelled form field (rule H5): the label, the control, an optional hint and the error — linked
 * with `aria-describedby`/`aria-invalid` so a screen reader reads the error with the field. The
 * control is passed as a function so it gets the wiring:
 *
 *   <FormField label="Code" required error={errors.code?.message}>
 *     {(field) => <Input {...field} {...register("code")} />}
 *   </FormField>
 */
export function FormField({
  label,
  required,
  description,
  error,
  className,
  labelClassName,
  children,
}: {
  label: string;
  required?: boolean;
  description?: string;
  error?: string;
  className?: string;
  /** Extra classes for the label — `md:sr-only` for a table-like row whose columns have headings. */
  labelClassName?: string;
  children: (field: FieldControlProps) => React.ReactNode;
}) {
  const id = useId();
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  const describedBy =
    [description ? hintId : null, error ? errorId : null].filter(Boolean).join(" ") || undefined;

  return (
    <div className={className ?? "grid gap-1.5"}>
      <Label htmlFor={id} className={labelClassName}>
        {label}
        {required && <span className="text-muted-foreground"> (required)</span>}
      </Label>
      {children({
        id,
        "aria-invalid": Boolean(error),
        "aria-describedby": describedBy,
        "aria-required": required,
      })}
      {description && (
        <p id={hintId} className="text-xs text-muted-foreground">
          {description}
        </p>
      )}
      {error && (
        <p id={errorId} className="text-xs text-destructive">
          {error}
        </p>
      )}
    </div>
  );
}

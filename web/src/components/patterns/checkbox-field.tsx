import { useId } from "react";
import { Checkbox } from "@/components/ui/checkbox";

/**
 * A yes/no setting: the box, its label and a hint saying what it changes — all clickable, the hint
 * linked for screen readers. Pass react-hook-form's `register(...)` result as the rest props.
 */
export function CheckboxField({
  label,
  hint,
  ...input
}: { label: string; hint?: string } & Omit<React.ComponentProps<typeof Checkbox>, "id">) {
  const id = useId();
  return (
    <div className="flex items-start gap-2">
      <Checkbox id={id} className="mt-0.5" aria-describedby={hint ? `${id}-hint` : undefined} {...input} />
      <label htmlFor={id} className="text-sm">
        <span className="font-medium">{label}</span>
        {hint && (
          <span id={`${id}-hint`} className="block text-xs text-muted-foreground">
            {hint}
          </span>
        )}
      </label>
    </div>
  );
}

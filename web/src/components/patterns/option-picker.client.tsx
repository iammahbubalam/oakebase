"use client"; // typing, a suggestion list and blur handling

import { useId, useState } from "react";
import { Input } from "@/components/ui/input";

export type PickerOption = {
  id: string;
  /** What the user sees and what filling the box with a suggestion writes: `MILK-1L — Fresh milk 1 L`. */
  label: string;
  /** Short exact identifiers that also select it when typed whole and left: the code. */
  keys?: readonly string[];
};

/**
 * Which option the typed text means: the exact label, else an exact key (a code typed whole), else the
 * only option whose label contains the text. Several matches select nothing — the user keeps typing.
 */
export function matchOption(options: readonly PickerOption[], text: string): PickerOption | undefined {
  const needle = text.trim().toLowerCase();
  if (!needle) return undefined;
  const exact =
    options.find((o) => o.label.toLowerCase() === needle) ??
    options.find((o) => o.keys?.some((key) => key.toLowerCase() === needle));
  if (exact) return exact;
  const partial = options.filter((o) => o.label.toLowerCase().includes(needle));
  return partial.length === 1 ? partial[0] : undefined;
}

/**
 * Type-ahead choice from a list of options — for suppliers, products and other lists too long for a
 * `<select>`. Uses the platform's `<datalist>`: no dependency, works on phones, and a screen reader
 * announces the suggestions. The form stores the option's **id**; the box shows its label. Text that
 * matches no option clears the value (the form's "required" message then speaks) and is replaced by the
 * chosen option's label when the user leaves the box.
 */
export function OptionPicker({
  options,
  value,
  onChange,
  placeholder,
  disabled,
  ref,
  ...field
}: {
  options: readonly PickerOption[];
  /** The selected option's id, or "" for none. */
  value: string;
  onChange: (id: string) => void;
  placeholder?: string;
  disabled?: boolean;
  /** For react-hook-form's `Controller`, so an error can focus the box. */
  ref?: React.Ref<HTMLInputElement>;
  /** From `<FormField>`: id and aria wiring. */
  id?: string;
  "aria-invalid"?: boolean;
  "aria-describedby"?: string;
  "aria-required"?: boolean;
}) {
  const listId = useId();
  const selected = options.find((o) => o.id === value);
  // While the user is typing the box shows what they typed; otherwise the selected option's label.
  const [draft, setDraft] = useState<string | null>(null);

  return (
    <>
      <Input
        {...field}
        ref={ref}
        type="text"
        role="combobox"
        aria-autocomplete="list"
        aria-expanded={false}
        autoComplete="off"
        list={listId}
        disabled={disabled}
        placeholder={placeholder}
        value={draft ?? selected?.label ?? ""}
        onChange={(event) => {
          setDraft(event.target.value);
          onChange(matchOption(options, event.target.value)?.id ?? "");
        }}
        onBlur={() => setDraft(null)}
      />
      <datalist id={listId}>
        {options.map((o) => (
          <option key={o.id} value={o.label} />
        ))}
      </datalist>
    </>
  );
}

"use client"; // typing, a suggestion list and blur handling

import { useId, useState } from "react";
import { cn } from "@/lib/cn";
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
export function matchOption<T extends PickerOption>(options: readonly T[], text: string): T | undefined {
  const needle = text.trim().toLowerCase();
  if (!needle) return undefined;
  const exact =
    options.find((o) => o.label.toLowerCase() === needle) ??
    options.find((o) => o.keys?.some((key) => key.toLowerCase() === needle));
  if (exact) return exact;
  const partial = options.filter((o) => o.label.toLowerCase().includes(needle));
  return partial.length === 1 ? partial[0] : undefined;
}

/** How many suggestions are drawn at once; typing narrows the rest. */
const MAX_SUGGESTIONS = 50;

/** The options the typed text narrows to (label or code contains it); everything, capped, when nothing is typed. */
export function suggestionsFor(options: readonly PickerOption[], text: string): PickerOption[] {
  const needle = text.trim().toLowerCase();
  const found = needle
    ? options.filter(
        (o) =>
          o.label.toLowerCase().includes(needle) || o.keys?.some((key) => key.toLowerCase().includes(needle)),
      )
    : options;
  return found.slice(0, MAX_SUGGESTIONS);
}

/**
 * Type-ahead choice from a list of options — for suppliers, products and other lists too long for a
 * `<select>`. The suggestions are our own list under the box (not the browser's `<datalist>`, whose pop-up cannot
 * be styled and is drawn by the operating system: black under a white field, or away from the field). Arrow keys
 * move, Enter picks, Escape closes; a screen reader announces it as a combobox with a listbox. The form stores the
 * option's **id**; the box shows its label. Text that matches no option clears the value (the form's "required"
 * message then speaks) and is replaced by the chosen option's label when the user leaves the box.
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
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);

  const suggestions = open ? suggestionsFor(options, draft ?? "") : [];
  const optionId = (index: number) => `${listId}-${index}`;

  const choose = (option: PickerOption) => {
    setDraft(null);
    setOpen(false);
    onChange(option.id);
  };

  return (
    <div className="relative">
      <Input
        {...field}
        ref={ref}
        type="text"
        role="combobox"
        aria-autocomplete="list"
        aria-expanded={suggestions.length > 0}
        aria-controls={suggestions.length > 0 ? listId : undefined}
        aria-activedescendant={suggestions.length > 0 ? optionId(active) : undefined}
        autoComplete="off"
        disabled={disabled}
        placeholder={placeholder}
        value={draft ?? selected?.label ?? ""}
        onFocus={() => {
          setOpen(true);
          setActive(0);
        }}
        onChange={(event) => {
          setDraft(event.target.value);
          setOpen(true);
          setActive(0);
          onChange(matchOption(options, event.target.value)?.id ?? "");
        }}
        onKeyDown={(event) => {
          if (event.key === "ArrowDown" || event.key === "ArrowUp") {
            event.preventDefault();
            setOpen(true);
            const count = Math.max(suggestions.length, 1);
            setActive((i) => (event.key === "ArrowDown" ? (i + 1) % count : (i - 1 + count) % count));
          } else if (event.key === "Enter" && suggestions.length > 0 && open) {
            const option = suggestions[active];
            if (option) {
              event.preventDefault(); // pick the suggestion, do not submit the form
              choose(option);
            }
          } else if (event.key === "Escape" && open) {
            event.stopPropagation();
            setOpen(false);
          }
        }}
        onBlur={() => {
          setDraft(null);
          setOpen(false);
        }}
      />
      {suggestions.length > 0 && (
        <ul
          id={listId}
          role="listbox"
          className="absolute top-full right-0 left-0 z-50 mt-1 max-h-60 overflow-auto rounded-lg border bg-popover p-1 text-sm text-popover-foreground shadow-md"
        >
          {suggestions.map((option, index) => (
            <li
              key={option.id}
              id={optionId(index)}
              role="option"
              aria-selected={option.id === value}
              // mousedown, not click: the box must not lose focus (and close the list) before the pick lands
              onMouseDown={(event) => {
                event.preventDefault();
                choose(option);
              }}
              onMouseEnter={() => setActive(index)}
              className={cn(
                "cursor-pointer rounded-md px-2 py-1.5",
                index === active && "bg-muted",
                option.id === value && "font-medium",
              )}
            >
              {option.label}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

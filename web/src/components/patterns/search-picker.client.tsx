"use client"; // typing, a server search behind it, a suggestion list and blur handling

import { keepPreviousData, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useId, useRef, useState } from "react";
import { Input } from "@/components/ui/input";
import { isApiError } from "@/data/api/errors";
import { cn } from "@/lib/cn";
import { matchOption, type PickerOption } from "./option-picker.client";

/** Asks the server for the options that match the typed text (empty text = the first few). */
export type SearchFn<T extends PickerOption> = (text: string, signal: AbortSignal) => Promise<T[]>;

/** The pause after the last keystroke before the server is asked. */
const DEBOUNCE_MS = 250;

/**
 * Type-ahead choice from a list **too long to load**: customers, suppliers, products. It looks and behaves like
 * `OptionPicker` (same keys, same combobox/listbox for a screen reader), but the suggestions are the server's answer
 * to what was typed — a few rows per search — so a page never reads a whole table to fill a box (review item H-5).
 *
 * The form stores the option's **id**; the box shows its label. `selected` is the option the current value already
 * stands for (an edit form, a `?customerId=` in the URL), resolved by the page with one read, so no list is needed
 * to show it. A search is keyed by `queryKey` plus the text, so the same text is not asked twice within 30 s and a
 * slow answer for old text never overwrites a newer one. Text that matches nothing clears the value.
 */
export function SearchPicker<T extends PickerOption>({
  queryKey,
  search,
  value,
  selected,
  onChange,
  placeholder,
  disabled,
  ref,
  ...field
}: {
  /** What the search depends on besides the text (kind, organization, filters) — the cache key. */
  queryKey: readonly unknown[];
  search: SearchFn<T>;
  /** The selected option's id, or "" for none. */
  value: string;
  /** The option `value` stands for, when the page already knows it. */
  selected?: T;
  /** The chosen id ("" for none) and, when one was chosen, the whole option (a form may keep more than the label). */
  onChange: (id: string, option?: T) => void;
  placeholder?: string;
  disabled?: boolean;
  ref?: React.Ref<HTMLInputElement>;
  id?: string;
  "aria-invalid"?: boolean;
  "aria-describedby"?: string;
  "aria-required"?: boolean;
}) {
  const listId = useId();
  const client = useQueryClient();
  const [draft, setDraft] = useState<string | null>(null);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const [chosen, setChosen] = useState<T | undefined>(undefined);
  const [asked, setAsked] = useState("");
  const autoPicked = useRef("");

  const typed = (draft ?? "").trim();
  useEffect(() => {
    if (typed === asked) return;
    const timer = setTimeout(() => setAsked(typed), typed === "" ? 0 : DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [typed, asked]);

  const query = useQuery({
    queryKey: [...queryKey, asked],
    queryFn: ({ signal }) => search(asked, signal),
    enabled: open,
    staleTime: 30_000,
    placeholderData: keepPreviousData,
  });
  const results = open ? (query.data ?? []) : [];
  const fresh = query.data !== undefined && !query.isPlaceholderData && asked === typed;

  // A text that names exactly one option (a code typed whole, or a fragment only one row has) selects it,
  // as typing into `OptionPicker` does — but only once the answer is for the text that is in the box now.
  const answer = query.data;
  useEffect(() => {
    if (!fresh || typed === "" || !answer) return;
    const match = matchOption(answer, typed);
    if (!match || match.id === value || autoPicked.current === `${match.id}|${typed}`) return;
    autoPicked.current = `${match.id}|${typed}`;
    setChosen(match);
    onChange(match.id, match);
  }, [fresh, typed, answer, value, onChange]);

  const current = value
    ? chosen?.id === value
      ? chosen
      : selected?.id === value
        ? selected
        : undefined
    : undefined;
  const optionId = (index: number) => `${listId}-${index}`;

  const choose = (option: T) => {
    autoPicked.current = "";
    setChosen(option);
    setDraft(null);
    setOpen(false);
    onChange(option.id, option);
  };

  /**
   * The person left the box with text that has not been answered yet (typed a name and tabbed on): ask now, select the
   * row the text names if there is exactly one, and only then drop the text — so a quick typist never loses the choice.
   */
  async function settle(text: string) {
    try {
      const rows = await client.fetchQuery({
        queryKey: [...queryKey, text],
        queryFn: ({ signal }) => search(text, signal),
        staleTime: 30_000,
      });
      const match = matchOption(rows, text);
      if (match) {
        setChosen(match);
        onChange(match.id, match);
      }
    } catch {
      // nothing was chosen; the form's "required" message speaks
    } finally {
      setDraft(null);
    }
  }

  const failed = query.isError
    ? isApiError(query.error) && query.error.status === 403
      ? "Not available to you."
      : "Couldn't search — try again."
    : null;

  return (
    <div className="relative">
      <Input
        {...field}
        ref={ref}
        type="text"
        role="combobox"
        aria-autocomplete="list"
        aria-expanded={results.length > 0}
        aria-controls={results.length > 0 ? listId : undefined}
        aria-activedescendant={results.length > 0 ? optionId(active) : undefined}
        autoComplete="off"
        disabled={disabled}
        placeholder={placeholder}
        value={draft ?? current?.label ?? ""}
        onFocus={() => {
          setOpen(true);
          setActive(0);
        }}
        onChange={(event) => {
          setDraft(event.target.value);
          setOpen(true);
          setActive(0);
          if (value !== "" && event.target.value !== current?.label) onChange("");
        }}
        onKeyDown={(event) => {
          if (event.key === "ArrowDown" || event.key === "ArrowUp") {
            event.preventDefault();
            setOpen(true);
            const count = Math.max(results.length, 1);
            setActive((i) => (event.key === "ArrowDown" ? (i + 1) % count : (i - 1 + count) % count));
          } else if (event.key === "Enter" && results.length > 0 && open) {
            const option = results[active];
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
          setOpen(false);
          if (typed && value === "") void settle(typed);
          else setDraft(null);
        }}
      />
      {open && (
        <div className="absolute top-full right-0 left-0 z-50 mt-1 rounded-lg border bg-popover text-sm text-popover-foreground shadow-md empty:hidden">
          {results.length > 0 ? (
            <ul id={listId} role="listbox" className="max-h-60 overflow-auto p-1">
              {results.map((option, index) => (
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
          ) : (
            <p role="status" className="px-3 py-2 text-muted-foreground">
              {failed ??
                (query.isFetching || typed !== asked
                  ? "Searching…"
                  : typed
                    ? `No match for “${typed}”.`
                    : "Nothing to choose from.")}
            </p>
          )}
        </div>
      )}
    </div>
  );
}

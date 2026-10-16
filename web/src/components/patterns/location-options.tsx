/** What a "which place" select needs to know about one place. */
export type LocationChoice = {
  id: string;
  /** `Name (CODE)`. */
  label: string;
  /** Nesting level, for indenting a tree. */
  depth?: number;
  /** When set the place is shown but cannot be chosen, and this is why ("isn't set up to sell"). */
  disabledReason?: string;
};

const INDENT = "   ";

/**
 * The `<option>`s of a "which place" select, in the order given (the caller sorts, usually in tree order), sub-places indented.
 * A place that cannot do the thing (no `SELL` capability, say) stays in the list **disabled with the reason**, so the person sees why
 * and where the fix is, rather than wondering where their shop went (guide §3.3). Pass as the children of a `Select`.
 */
export function LocationOptions({ choices }: { choices: readonly LocationChoice[] }) {
  return (
    <>
      {choices.map((choice) => (
        <option key={choice.id} value={choice.id} disabled={choice.disabledReason !== undefined}>
          {INDENT.repeat(choice.depth ?? 0)}
          {choice.label}
          {choice.disabledReason ? ` — ${choice.disabledReason}` : ""}
        </option>
      ))}
    </>
  );
}

/**
 * The id to pre-select: the one place that can be chosen, when there is exactly one (a disabled place is not a choice).
 * Several or none → "", so the person chooses on purpose.
 */
export function soleChoiceId(choices: readonly LocationChoice[]): string {
  const usable = choices.filter((choice) => choice.disabledReason === undefined);
  return usable.length === 1 ? (usable[0]?.id ?? "") : "";
}

/**
 * The row of filters above a list or ledger. Layout only — each filter is its own control
 * (`SelectFilter`, `PartyFilter`, `DateRangeFilter`, `SearchBox`) and keeps its value in the URL (rule D4).
 * Render it before the data, so a failing filter can always be undone.
 */
export function FilterBar({ children }: { children: React.ReactNode }) {
  return (
    <section
      aria-label="Filters"
      className="mb-4 grid grid-cols-1 items-end gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2 lg:grid-cols-4"
    >
      {children}
    </section>
  );
}

import { cn } from "@/lib/cn";

/**
 * A titled block of a record's fields, as a definition list (screen readers read "label, value").
 * Used by every detail page.
 */
export function DetailSection({
  title,
  children,
  className,
  plain = false,
}: {
  title: string;
  children: React.ReactNode;
  className?: string;
  /** Free text (notes) rather than label/value fields: a plain block, not a definition list (a `<dl>` may only hold terms and definitions). */
  plain?: boolean;
}) {
  return (
    <section className={cn("rounded-lg border p-4", className)}>
      <h2 className="mb-3 text-sm font-semibold">{title}</h2>
      {plain ? <div>{children}</div> : <dl className="divide-y">{children}</dl>}
    </section>
  );
}

/** One field. An empty value shows a dash, never a blank. `mono` for codes and numbers to copy. */
export function DetailField({
  label,
  value,
  mono,
}: {
  label: string;
  value: React.ReactNode;
  mono?: boolean;
}) {
  const empty = value === null || value === undefined || value === "";
  return (
    <div className="grid grid-cols-[10rem_1fr] gap-2 py-1.5 text-sm">
      <dt className="text-muted-foreground">{label}</dt>
      {empty ? (
        <dd className="text-muted-foreground">—</dd>
      ) : (
        <dd className={mono ? "font-mono text-xs leading-5" : undefined}>{value}</dd>
      )}
    </div>
  );
}

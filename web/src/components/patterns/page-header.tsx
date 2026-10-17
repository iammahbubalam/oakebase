import { PrintButton } from "./print-button.client";

export function PageHeader({
  title,
  description,
  actions,
  printable = false,
}: {
  title: string;
  description?: string;
  actions?: React.ReactNode;
  /** A document page: adds a Print button (the print styles do the rest). */
  printable?: boolean;
}) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">{title}</h1>
        {description && <p className="text-sm text-muted-foreground">{description}</p>}
      </div>
      {(actions || printable) && (
        <div className="flex flex-wrap items-center gap-2 print:hidden">
          {actions}
          {printable && <PrintButton />}
        </div>
      )}
    </div>
  );
}

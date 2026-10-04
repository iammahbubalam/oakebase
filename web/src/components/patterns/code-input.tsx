import { Input } from "@/components/ui/input";
import { cn } from "@/lib/cn";

/** The input for a new record's business code: monospace, upper-case as typed, no autofill. */
export function CodeInput({ className, ...props }: React.ComponentProps<typeof Input>) {
  return (
    <Input
      autoComplete="off"
      spellCheck={false}
      className={cn("font-mono uppercase", className)}
      {...props}
    />
  );
}

/** A saved record's code — shown, never editable: documents and other records quote it. */
export function FixedCode({ code, note }: { code: string; note?: string }) {
  return (
    <div className="grid gap-1.5 text-sm">
      <span className="font-medium">Code</span>
      <span className="font-mono leading-8">{code}</span>
      {note && <span className="text-xs text-muted-foreground">{note}</span>}
    </div>
  );
}

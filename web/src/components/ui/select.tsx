import * as React from "react";
import { cn } from "@/lib/cn";

/**
 * A native `<select>` styled like `Input`. Native on purpose: keyboard, screen readers and phones
 * all handle it without JavaScript, and ERP option lists are short enough not to need search
 * (a searchable picker for products/customers comes separately).
 */
function Select({ className, children, ...props }: React.ComponentProps<"select">) {
  return (
    <select
      data-slot="select"
      className={cn(
        "h-8 w-full min-w-0 rounded-lg border border-input bg-transparent px-2 py-1 text-base transition-colors outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 disabled:pointer-events-none disabled:cursor-not-allowed disabled:opacity-50 aria-invalid:border-destructive aria-invalid:ring-3 aria-invalid:ring-destructive/20 md:text-sm",
        className,
      )}
      {...props}
    >
      {children}
    </select>
  );
}

export { Select };

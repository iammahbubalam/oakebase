"use client"; // opens the browser's print dialog

import { PrinterIcon } from "lucide-react";
import { Button } from "@/components/ui/button";

/** Prints the page the way a document should look (the shell, the buttons and the filters are left out by the print styles). */
export function PrintButton({ label = "Print" }: { label?: string }) {
  return (
    <Button type="button" variant="outline" size="sm" className="print:hidden" onClick={() => window.print()}>
      <PrinterIcon data-icon="inline-start" />
      {label}
    </Button>
  );
}

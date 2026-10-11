"use client"; // choosing a date updates the URL

import { useState } from "react";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";

/**
 * A "From date / To date" pair for a list or ledger. The URL is the state (rule D4) and holds plain
 * dates (`?from=2026-10-01&to=2026-10-31`); the server turns them into the organization's day
 * boundaries (`dateRangeToInstants`). The two inputs limit each other, so a range that ends before it
 * starts cannot be picked. `from` and `to` are the values the page already parsed from the URL.
 */
export function DateRangeFilter({ from, to }: { from?: string; to?: string }) {
  const update = useUpdateSearchParams();
  // What the user just picked shows at once; the URL (and so `from`/`to`) follows after the server round trip.
  const [draft, setDraft] = useState<{ from?: string; to?: string }>({});
  // When the URL catches up (or changes for another reason), what it says wins again.
  const [seen, setSeen] = useState({ from, to });
  if (seen.from !== from || seen.to !== to) {
    setSeen({ from, to });
    setDraft({});
  }
  const shownFrom = draft.from ?? from ?? "";
  const shownTo = draft.to ?? to ?? "";
  const pick = (key: "from" | "to", value: string) => {
    setDraft((d) => ({ ...d, [key]: value }));
    update({ [key]: value || undefined });
  };

  return (
    <>
      <FormField label="From date">
        {(field) => (
          <Input
            {...field}
            type="date"
            value={shownFrom}
            max={shownTo || undefined}
            onChange={(e) => pick("from", e.target.value)}
          />
        )}
      </FormField>
      <FormField label="To date">
        {(field) => (
          <Input
            {...field}
            type="date"
            value={shownTo}
            min={shownFrom || undefined}
            onChange={(e) => pick("to", e.target.value)}
          />
        )}
      </FormField>
      {(shownFrom || shownTo) && (
        <div className="flex items-end">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => {
              setDraft({ from: "", to: "" });
              update({ from: undefined, to: undefined });
            }}
          >
            Clear dates
          </Button>
        </div>
      )}
    </>
  );
}

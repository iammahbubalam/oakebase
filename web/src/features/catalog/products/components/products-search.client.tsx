"use client"; // typing updates the URL

import { SearchIcon } from "lucide-react";
import { useEffect, useState } from "react";
import { Input } from "@/components/ui/input";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";

/**
 * Search by code prefix or name (`?q=`). The URL is the state (rule D4): the page re-renders on the
 * server with the new search, and a refresh or a shared link shows the same list.
 */
export function ProductsSearch({ initial }: { initial?: string }) {
  const [value, setValue] = useState(initial ?? "");
  const update = useUpdateSearchParams();

  useEffect(() => {
    if (value.trim() === (initial ?? "")) return;
    const timer = setTimeout(() => update({ q: value.trim() }), 300);
    return () => clearTimeout(timer);
  }, [value, initial, update]);

  return (
    <div className="relative w-full max-w-xs">
      <SearchIcon className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
      <Input
        type="search"
        aria-label="Search products by code or name"
        placeholder="Search code or name"
        className="pl-8"
        value={value}
        onChange={(e) => setValue(e.target.value)}
      />
    </div>
  );
}

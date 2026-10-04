"use client"; // typing updates the URL

import { SearchIcon } from "lucide-react";
import { useEffect, useState } from "react";
import { Input } from "@/components/ui/input";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";

/**
 * A list's search box. The URL is the state (rule D4): typing updates `?<param>=` after a short
 * pause, the page re-renders on the server with it, and a refresh or a shared link shows the same
 * list.
 */
export function SearchBox({
  label,
  placeholder,
  initial,
  param = "q",
}: {
  /** Read by screen readers: "Search products by code or name". */
  label: string;
  placeholder: string;
  initial?: string;
  param?: string;
}) {
  const [value, setValue] = useState(initial ?? "");
  const update = useUpdateSearchParams();

  useEffect(() => {
    if (value.trim() === (initial ?? "")) return;
    const timer = setTimeout(() => update({ [param]: value.trim() }), 300);
    return () => clearTimeout(timer);
  }, [value, initial, param, update]);

  return (
    <div className="relative w-full max-w-xs">
      <SearchIcon className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
      <Input
        type="search"
        aria-label={label}
        placeholder={placeholder}
        className="pl-8"
        value={value}
        onChange={(e) => setValue(e.target.value)}
      />
    </div>
  );
}

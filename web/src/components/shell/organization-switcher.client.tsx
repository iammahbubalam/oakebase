"use client"; // changing organization clears the browser cache and navigates

import { useQueryClient } from "@tanstack/react-query";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { switchOrganizationPath } from "@/lib/url/org-path";

export type OrganizationOption = { slug: string; name: string };

/**
 * Shows the current organization; lets a user who may see several switch to the same page in
 * another one. The whole query cache is cleared first, so not one row of the previous organization
 * can be shown in the next (ADR-012, rule D6).
 */
export function OrganizationSwitcher({
  current,
  options,
}: {
  current: OrganizationOption;
  options: OrganizationOption[];
}) {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const queryClient = useQueryClient();

  if (options.length <= 1) {
    return <span className="text-sm text-muted-foreground">{current.name}</span>;
  }

  function switchTo(slug: string) {
    if (slug === current.slug) return;
    queryClient.clear();
    const search = searchParams.toString();
    router.push(switchOrganizationPath(pathname, search ? `?${search}` : "", slug));
  }

  return (
    <select
      aria-label="Organization"
      className="h-8 rounded-md border bg-background px-2 text-sm"
      value={current.slug}
      onChange={(e) => switchTo(e.target.value)}
    >
      {options.map((o) => (
        <option key={o.slug} value={o.slug}>
          {o.name}
        </option>
      ))}
    </select>
  );
}

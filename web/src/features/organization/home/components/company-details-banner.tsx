import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";

export function CompanyDetailsBanner({ orgSlug }: { orgSlug: string }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-4 rounded-lg border border-primary/20 bg-primary/5 p-4 text-sm shadow-xs">
      <div>
        <p className="font-semibold text-foreground">Complete your company profile</p>
        <p className="text-muted-foreground">
          Your organization is currently named &ldquo;Main Organization&rdquo;. Set your legal business name,
          tax code, and address.
        </p>
      </div>
      <Link href={orgPath(orgSlug, "/organization")} className={buttonVariants({ size: "sm" })}>
        Company details
      </Link>
    </div>
  );
}

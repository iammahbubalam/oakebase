import { Building2Icon, WarehouseIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Card, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { monthName, type CompanyDetails } from "../mappers";
import { EditCompanyButton } from "./edit-company-button.client";

/** The organization page (W-035): company details, then the way to its branches and warehouses. */
export function CompanyPage({
  company,
  orgSlug,
  canManage,
  links,
}: {
  /** `null` when the user may not read the organization record (they can still reach branches/warehouses). */
  company: CompanyDetails | null;
  orgSlug: string;
  canManage: boolean;
  links: { branches: boolean; warehouses: boolean };
}) {
  return (
    <>
      <PageHeader
        title={company?.name ?? "Organization"}
        description="Company details, branches and warehouses."
        actions={company && canManage ? <EditCompanyButton company={company} /> : null}
      />
      {company && (
        <section aria-labelledby="company-title" className="mb-6 max-w-3xl rounded-lg border p-4">
          <div className="mb-3 flex items-center gap-2">
            <h2 id="company-title" className="text-sm font-semibold">
              Company details
            </h2>
            <StatusBadge {...LIFECYCLE_STATUS[company.status]} />
          </div>
          <dl className="grid gap-x-6 sm:grid-cols-2">
            <Field label="Code" value={<span className="font-mono">{company.code}</span>} />
            <Field label="Legal name" value={company.legalName} />
            <Field
              label="BIN"
              value={company.bin ? <span className="font-mono">{company.bin}</span> : null}
            />
            <Field label="Base currency" value={company.baseCurrency} />
            <Field label="Fiscal year starts" value={monthName(company.fiscalYearStartMonth)} />
            <Field label="Timezone" value={company.timezone} />
          </dl>
        </section>
      )}
      <div className="grid max-w-3xl gap-3 sm:grid-cols-2">
        {links.branches && (
          <Link href={orgPath(orgSlug, "/organization/branches")}>
            <Card className="h-full transition-colors hover:bg-muted/50">
              <CardHeader>
                <CardTitle className="flex items-center gap-2 text-base">
                  <Building2Icon className="size-4" aria-hidden />
                  Branches
                </CardTitle>
                <CardDescription>Offices and shops that sell and buy.</CardDescription>
              </CardHeader>
            </Card>
          </Link>
        )}
        {links.warehouses && (
          <Link href={orgPath(orgSlug, "/organization/warehouses")}>
            <Card className="h-full transition-colors hover:bg-muted/50">
              <CardHeader>
                <CardTitle className="flex items-center gap-2 text-base">
                  <WarehouseIcon className="size-4" aria-hidden />
                  Warehouses
                </CardTitle>
                <CardDescription>Where stock is kept.</CardDescription>
              </CardHeader>
            </Card>
          </Link>
        )}
      </div>
    </>
  );
}

function Field({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[9rem_1fr] gap-2 border-b py-1.5 text-sm last:border-0 sm:[&:nth-last-child(2)]:border-0">
      <dt className="text-muted-foreground">{label}</dt>
      <dd>{value === null || value === "" ? <span className="text-muted-foreground">—</span> : value}</dd>
    </div>
  );
}

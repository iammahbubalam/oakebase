import { DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { monthName, type CompanyDetails } from "../mappers";
import { EditCompanyButton } from "./edit-company-button.client";

/** The organization page (W-035): the company details. Locations and org units follow in G3 slice 2. */
export function CompanyPage({
  company,
  canManage,
}: {
  /** `null` when the user may not read the organization record (they still work in it). */
  company: CompanyDetails | null;
  canManage: boolean;
}) {
  return (
    <>
      <PageHeader
        title={company?.name ?? "Organization"}
        description="Company details."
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
            <DetailField label="Code" value={<span className="font-mono">{company.code}</span>} />
            <DetailField label="Legal name" value={company.legalName} />
            <DetailField
              label="BIN"
              value={company.bin ? <span className="font-mono">{company.bin}</span> : null}
            />
            <DetailField label="Base currency" value={company.baseCurrency} />
            <DetailField label="Fiscal year starts" value={monthName(company.fiscalYearStartMonth)} />
            <DetailField label="Timezone" value={company.timezone} />
          </dl>
        </section>
      )}
    </>
  );
}

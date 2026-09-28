import { redirect } from "next/navigation";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { homeOrganization } from "@/data/session/resolve-organization";
import { orgPath } from "@/lib/url/org-path";

/** `/` → the user's own organization (ADR-012). */
export default async function RootPage() {
  const organization = await homeOrganization();
  if (organization) redirect(orgPath(organization.slug));
  return (
    <main className="p-6">
      <PageHeader title="No organization yet" />
      <EmptyState title="There is no organization you can work in.">
        A super admin creates the first organization; everyone else is given access to one.
      </EmptyState>
    </main>
  );
}

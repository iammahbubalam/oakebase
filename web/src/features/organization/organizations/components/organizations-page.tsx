import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import type { OrganizationRow } from "../mappers";
import { NewOrganizationButton, OrganizationStatusButton } from "./organization-actions.client";

/** Every company on this deployment, for a super administrator: open one, create one, archive or activate one. */
export function OrganizationsPage({ organizations }: { organizations: OrganizationRow[] }) {
  return (
    <>
      <PageHeader
        title="Companies"
        description="Every company on this system. Each has its own books, branches, warehouses and users."
        actions={<NewOrganizationButton />}
      />
      {organizations.length === 0 ? (
        <EmptyState title="No companies yet." />
      ) : (
        <div className="rounded-lg border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-32">Code</TableHead>
                <TableHead>Name</TableHead>
                <TableHead className="w-24">Currency</TableHead>
                <TableHead className="w-48">Timezone</TableHead>
                <TableHead className="w-28">Status</TableHead>
                <TableHead className="w-48 text-right">Actions</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {organizations.map((o) => (
                <TableRow key={o.id}>
                  <TableCell className="font-mono text-xs">{o.code}</TableCell>
                  <TableCell>
                    <div className="font-medium">{o.name}</div>
                    {o.legalName && <div className="text-xs text-muted-foreground">{o.legalName}</div>}
                  </TableCell>
                  <TableCell className="text-muted-foreground">{o.baseCurrency}</TableCell>
                  <TableCell className="text-muted-foreground">{o.timezone}</TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[o.status]} />
                  </TableCell>
                  <TableCell>
                    <div className="flex justify-end gap-1">
                      {o.status === "ACTIVE" && (
                        <Link
                          href={orgPath(o.code.toLowerCase(), "/")}
                          className="inline-flex h-6 items-center rounded-md px-2 text-xs font-medium hover:bg-muted"
                          aria-label={`Open ${o.code}`}
                        >
                          Open
                        </Link>
                      )}
                      <OrganizationStatusButton organization={o} />
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      )}
    </>
  );
}

import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import type { BranchRow } from "../mappers";
import { BranchActions, NewBranchButton } from "./branch-actions.client";

/** Branches (W-036): a small server-rendered list; create, edit and archive in place. */
export function BranchesPage({
  organizationId,
  orgSlug,
  branches,
  canCreate,
  manageable,
}: {
  organizationId: string;
  orgSlug: string;
  branches: BranchRow[];
  canCreate: boolean;
  /** Ids of the branches this user may edit/archive (BRANCH_MANAGE at that branch or the organization). */
  manageable: string[];
}) {
  const showActions = manageable.length > 0;
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/organization")} className="hover:underline">
          Organization
        </Link>
        <span aria-hidden> / </span>Branches
      </nav>
      <PageHeader
        title="Branches"
        description="Offices and shops that sell and buy."
        actions={canCreate ? <NewBranchButton organizationId={organizationId} /> : null}
      />
      {branches.length === 0 ? (
        <EmptyState title="No branches you can see yet." />
      ) : (
        <div className="rounded-lg border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-32">Code</TableHead>
                <TableHead className="w-56">Name</TableHead>
                <TableHead>Address</TableHead>
                <TableHead className="w-40">Phone</TableHead>
                <TableHead className="w-28">Status</TableHead>
                {showActions && <TableHead className="w-48 text-right">Actions</TableHead>}
              </TableRow>
            </TableHeader>
            <TableBody>
              {branches.map((b) => (
                <TableRow key={b.id}>
                  <TableCell className="font-mono text-xs">{b.code}</TableCell>
                  <TableCell className="font-medium">{b.name}</TableCell>
                  <TableCell className="max-w-sm truncate text-muted-foreground">{b.place ?? "—"}</TableCell>
                  <TableCell className="text-muted-foreground">{b.phone ?? "—"}</TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[b.status]} />
                  </TableCell>
                  {showActions && (
                    <TableCell>
                      {manageable.includes(b.id) && (
                        <BranchActions organizationId={organizationId} branch={b} />
                      )}
                    </TableCell>
                  )}
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      )}
    </>
  );
}

import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { ACCOUNT_ROLES, ACCOUNT_TYPES, type AccountRow } from "../mappers";
import { AccountActions, NewAccountButton } from "./account-actions.client";

/** The chart of accounts (W-071): a tree in reading order; create, edit and archive in place. */
export function AccountsPage({
  organizationId,
  orgSlug,
  accounts,
  chart,
  canManage,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  accounts: AccountRow[];
  /** The whole chart, for the parent and role choices (the list above may be filtered). */
  chart: AccountRow[];
  canManage: boolean;
  /** The status filter bar, rendered by the route so it stays when a load fails. */
  filters?: React.ReactNode;
}) {
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/accounting")} className="hover:underline">
          Accounting
        </Link>
        <span aria-hidden> / </span>Chart of accounts
      </nav>
      <PageHeader
        title="Chart of accounts"
        description="Where every amount is recorded. The role says which automatic posting lands on an account."
        actions={canManage ? <NewAccountButton organizationId={organizationId} chart={chart} /> : null}
      />
      {filters}
      {accounts.length === 0 ? (
        <EmptyState title="No accounts match" />
      ) : (
        <div className="overflow-x-auto rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-28">Code</TableHead>
                <TableHead>Name</TableHead>
                <TableHead className="w-28">Type</TableHead>
                <TableHead className="w-24">Normal</TableHead>
                <TableHead>Role</TableHead>
                <TableHead className="w-24">Status</TableHead>
                {canManage && <TableHead className="w-44 text-right">Actions</TableHead>}
              </TableRow>
            </TableHeader>
            <TableBody>
              {accounts.map((a) => (
                <TableRow key={a.id} className={a.status === "ARCHIVED" ? "text-muted-foreground" : ""}>
                  <TableCell className="font-mono text-xs">{a.code}</TableCell>
                  <TableCell>
                    <Link
                      href={orgPath(orgSlug, `/accounting/accounts/${a.id}`)}
                      style={{ paddingLeft: `${a.depth * 1.25}rem` }}
                      className={`hover:underline ${a.postable ? "" : "font-semibold"}`}
                    >
                      {a.name}
                    </Link>
                    {!a.postable && <span className="ml-2 text-xs text-muted-foreground">(heading)</span>}
                  </TableCell>
                  <TableCell>{ACCOUNT_TYPES[a.accountType]}</TableCell>
                  <TableCell className="capitalize">{a.normalBalance.toLowerCase()}</TableCell>
                  <TableCell className="text-sm">{a.role ? ACCOUNT_ROLES[a.role] : "—"}</TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[a.status]} />
                  </TableCell>
                  {canManage && (
                    <TableCell>
                      <AccountActions organizationId={organizationId} account={a} chart={chart} />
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

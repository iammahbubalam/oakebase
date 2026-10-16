import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { cn } from "@/lib/cn";
import { orgPath } from "@/lib/url/org-path";
import { kindLabel } from "../mappers";
import type { OrgUnitsScreen } from "../screen";
import {
  AddInsideOrgUnitButton,
  EditOrgUnitButton,
  NewOrgUnitButton,
  OrgUnitStatusButton,
} from "./org-unit-actions.client";

const INDENT_REM = 1.25;

/** The Org units screen: who is responsible, as a tree (region ▸ area ▸ branch…), with the actions the person's authority allows. */
export function OrgUnitsPage({ screen, orgSlug }: { screen: OrgUnitsScreen; orgSlug: string }) {
  const { rows, form, canCreate } = screen;
  return (
    <>
      <PageHeader
        title="Org units"
        description="Who is responsible for which places — regions, areas, branches. Optional: a one-shop business needs none."
        actions={canCreate ? <NewOrgUnitButton context={form} /> : null}
      />
      <p className="-mt-2 mb-4 text-sm text-muted-foreground">
        Also:{" "}
        <Link href={orgPath(orgSlug, "/organization/locations")} className="underline underline-offset-4">
          Locations
        </Link>
      </p>
      {rows.length === 0 ? (
        <EmptyState title="No org units you can see yet.">
          {canCreate ? "Add one when you want to group places under someone's responsibility." : null}
        </EmptyState>
      ) : (
        <div className="overflow-x-auto rounded-lg border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Org unit</TableHead>
                <TableHead className="w-40">Kind</TableHead>
                <TableHead className="w-28">Status</TableHead>
                <TableHead className="w-64 text-right">Actions</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {rows.map((unit) => (
                <TableRow key={unit.id} className={cn(unit.status === "ARCHIVED" && "text-muted-foreground")}>
                  <TableCell>
                    <div
                      className="font-medium"
                      style={{ paddingInlineStart: `${unit.depth * INDENT_REM}rem` }}
                    >
                      {unit.name} <span className="font-mono text-xs text-muted-foreground">{unit.code}</span>
                    </div>
                  </TableCell>
                  <TableCell>{kindLabel(unit.kind)}</TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[unit.status]} />
                  </TableCell>
                  <TableCell>
                    <div className="flex justify-end gap-1">
                      {unit.status === "ACTIVE" && form.parents.some((p) => p.id === unit.id) && (
                        <AddInsideOrgUnitButton context={form} unit={unit} />
                      )}
                      {unit.canManage && <EditOrgUnitButton context={form} unit={unit} />}
                      {unit.canManage && (
                        <OrgUnitStatusButton organizationId={form.organizationId} unit={unit} />
                      )}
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

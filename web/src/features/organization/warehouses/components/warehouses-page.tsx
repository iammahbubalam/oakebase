import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { WAREHOUSE_TYPES, type WarehouseRow } from "../mappers";
import { NewWarehouseButton, WarehouseActions } from "./warehouse-actions.client";

/** Warehouses (W-037): a small server-rendered list; create, edit and archive in place. */
export function WarehousesPage({
  organizationId,
  orgSlug,
  warehouses,
  canCreate,
  manageable,
}: {
  organizationId: string;
  orgSlug: string;
  warehouses: WarehouseRow[];
  canCreate: boolean;
  manageable: string[];
}) {
  const showActions = manageable.length > 0;
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/organization")} className="hover:underline">
          Organization
        </Link>
        <span aria-hidden> / </span>Warehouses
      </nav>
      <PageHeader
        title="Warehouses"
        description="Where stock is kept."
        actions={canCreate ? <NewWarehouseButton organizationId={organizationId} /> : null}
      />
      {warehouses.length === 0 ? (
        <EmptyState title="No warehouses you can see yet." />
      ) : (
        <div className="rounded-lg border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-36">Code</TableHead>
                <TableHead>Name</TableHead>
                <TableHead className="w-44">Type</TableHead>
                <TableHead className="w-40">Negative stock</TableHead>
                <TableHead className="w-28">Status</TableHead>
                {showActions && <TableHead className="w-48 text-right">Actions</TableHead>}
              </TableRow>
            </TableHeader>
            <TableBody>
              {warehouses.map((w) => (
                <TableRow key={w.id}>
                  <TableCell className="font-mono text-xs">{w.code}</TableCell>
                  <TableCell className="font-medium">{w.name}</TableCell>
                  <TableCell className="text-muted-foreground">{WAREHOUSE_TYPES[w.type].label}</TableCell>
                  <TableCell className="text-muted-foreground">
                    {w.allowNegativeStock ? "Allowed" : "Not allowed"}
                  </TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[w.status]} />
                  </TableCell>
                  {showActions && (
                    <TableCell>
                      {manageable.includes(w.id) && (
                        <WarehouseActions organizationId={organizationId} warehouse={w} />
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

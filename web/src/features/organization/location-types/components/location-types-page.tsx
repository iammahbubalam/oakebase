import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Badge } from "@/components/ui/badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { cn } from "@/lib/cn";
import { orgPath } from "@/lib/url/org-path";
import { capabilityLabel } from "../../capabilities";
import type { LocationTypeRow } from "../mappers";
import {
  EditLocationTypeButton,
  LocationTypeStatusButton,
  NewLocationTypeButton,
} from "./location-type-actions.client";

/** The Location types screen: the built-in kinds (read-only) and the company's own (managed by whoever holds `LOCATION_TYPE_MANAGE`). */
export function LocationTypesPage({
  types,
  organizationId,
  orgSlug,
  canManage,
}: {
  types: LocationTypeRow[];
  organizationId: string;
  orgSlug: string;
  canManage: boolean;
}) {
  return (
    <>
      <PageHeader
        title="Location types"
        description="The kinds of place this company has. A type only sets what a new place starts able to do."
        actions={canManage ? <NewLocationTypeButton organizationId={organizationId} /> : null}
      />
      <p className="-mt-2 mb-4 text-sm text-muted-foreground">
        Also:{" "}
        <Link href={orgPath(orgSlug, "/organization/locations")} className="underline underline-offset-4">
          Locations
        </Link>
      </p>
      {types.length === 0 ? (
        <EmptyState title="No location types to show." />
      ) : (
        <div className="overflow-x-auto rounded-lg border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-40">Code</TableHead>
                <TableHead>Name</TableHead>
                <TableHead>New places start able to</TableHead>
                <TableHead className="w-28">Status</TableHead>
                <TableHead className="w-40 text-right">Actions</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {types.map((type) => (
                <TableRow key={type.id} className={cn(type.status === "ARCHIVED" && "text-muted-foreground")}>
                  <TableCell className="font-mono text-xs">{type.code}</TableCell>
                  <TableCell>
                    <span className="font-medium">{type.name}</span>
                    {type.system && (
                      <Badge variant="outline" className="ml-2">
                        Built in
                      </Badge>
                    )}
                  </TableCell>
                  <TableCell>
                    <div className="flex flex-wrap gap-1">
                      {type.capabilities.length === 0 ? (
                        <span className="text-xs text-muted-foreground">Nothing</span>
                      ) : (
                        type.capabilities.map((code) => (
                          <Badge key={code} variant="secondary">
                            {capabilityLabel(code)}
                          </Badge>
                        ))
                      )}
                    </div>
                  </TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[type.status]} />
                  </TableCell>
                  <TableCell>
                    <div className="flex justify-end gap-1">
                      {canManage && !type.system && (
                        <>
                          <EditLocationTypeButton organizationId={organizationId} type={type} />
                          <LocationTypeStatusButton organizationId={organizationId} type={type} />
                        </>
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

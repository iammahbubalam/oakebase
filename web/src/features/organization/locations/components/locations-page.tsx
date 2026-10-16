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
import { addressSummary } from "../mappers";
import type { LocationsScreen } from "../screen";
import { EditLocationButton, LocationStatusButton, NewLocationButton } from "./location-actions.client";

const INDENT_REM = 1.25;

/** The Locations screen: every place the person reaches as a tree, what each can do, and the actions their authority allows. */
export function LocationsPage({ screen, orgSlug }: { screen: LocationsScreen; orgSlug: string }) {
  const { rows, form, canCreate } = screen;
  return (
    <>
      <PageHeader
        title="Locations"
        description="Where things physically are — shops, warehouses and the rooms inside them."
        actions={canCreate ? <NewLocationButton context={form} /> : null}
      />
      <p className="-mt-2 mb-4 text-sm text-muted-foreground">
        Also:{" "}
        <Link href={orgPath(orgSlug, "/organization/org-units")} className="underline underline-offset-4">
          Org units
        </Link>{" "}
        (who is responsible) ·{" "}
        <Link
          href={orgPath(orgSlug, "/organization/location-types")}
          className="underline underline-offset-4"
        >
          Location types
        </Link>
      </p>
      {rows.length === 0 ? (
        <EmptyState title="No locations you can see yet.">
          {canCreate
            ? "Create the first one — a shop or a warehouse."
            : "Someone who manages locations can add one."}
        </EmptyState>
      ) : (
        <div className="overflow-x-auto rounded-lg border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Location</TableHead>
                <TableHead className="w-36">Type</TableHead>
                <TableHead>Can do</TableHead>
                <TableHead className="w-44">Org unit</TableHead>
                <TableHead className="w-28">Status</TableHead>
                <TableHead className="w-44 text-right">Actions</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {rows.map((place) => (
                <TableRow
                  key={place.id}
                  className={cn(place.status === "ARCHIVED" && "text-muted-foreground")}
                >
                  <TableCell>
                    <div style={{ paddingInlineStart: `${place.depth * INDENT_REM}rem` }}>
                      <div className="font-medium">
                        {place.name}{" "}
                        <span className="font-mono text-xs text-muted-foreground">{place.code}</span>
                      </div>
                      {addressSummary(place.address) && (
                        <div className="text-xs text-muted-foreground">{addressSummary(place.address)}</div>
                      )}
                    </div>
                  </TableCell>
                  <TableCell>{place.typeName ?? "—"}</TableCell>
                  <TableCell>
                    <div className="flex flex-wrap gap-1">
                      {place.system ? (
                        <Badge variant="outline">System place</Badge>
                      ) : place.capabilities.length === 0 ? (
                        <span className="text-xs text-muted-foreground">Nothing yet</span>
                      ) : (
                        place.capabilities.map((code) => (
                          <Badge key={code} variant="secondary">
                            {capabilityLabel(code)}
                          </Badge>
                        ))
                      )}
                    </div>
                  </TableCell>
                  <TableCell>{place.orgUnitName ?? "—"}</TableCell>
                  <TableCell>
                    <StatusBadge {...LIFECYCLE_STATUS[place.status]} />
                  </TableCell>
                  <TableCell>
                    <div className="flex justify-end gap-1">
                      {place.canEditBasics && <EditLocationButton context={form} place={place} />}
                      {place.canManageStructure && (
                        <LocationStatusButton organizationId={form.organizationId} place={place} />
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

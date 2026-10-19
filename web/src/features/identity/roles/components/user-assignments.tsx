import Link from "next/link";
import type { LocationChoice } from "@/components/patterns/location-options";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { Badge } from "@/components/ui/badge";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { orgPath } from "@/lib/url/org-path";
import { SCOPE_TYPE_LABELS, type AssignmentRow } from "../mappers";
import { AssignRoleButton, RevokeAssignmentButton } from "./assignment-actions.client";

export interface UserAssignmentsProps {
  organizationId: string;
  accountId: string;
  orgSlug: string;
  timeZone: string | null;
  assignments: AssignmentRow[];
  roles: { id: string; code: string; name: string }[];
  orgUnits: LocationChoice[];
  canOrganization: boolean;
  locations: LocationChoice[];
  canAssign: boolean;
  /**
   * May the caller take roles away from this account. Defaults to {@link canAssign}; false for an account that holds more than the caller
   * does (the server refuses it as "not found", so the button is not offered).
   */
  canRemove?: boolean;
}

export function UserAssignments({
  organizationId,
  accountId,
  orgSlug,
  timeZone,
  assignments,
  roles,
  orgUnits,
  canOrganization,
  locations,
  canAssign,
  canRemove = canAssign,
}: UserAssignmentsProps) {
  return (
    <Card>
      <CardHeader>
        <div className="flex items-center gap-2">
          <CardTitle>Role assignments</CardTitle>
          <Badge variant="secondary">{assignments.length}</Badge>
        </div>
        {canAssign && (
          <CardAction>
            <AssignRoleButton
              organizationId={organizationId}
              accountId={accountId}
              roles={roles}
              orgUnits={orgUnits}
              canOrganization={canOrganization}
              locations={locations}
            />
          </CardAction>
        )}
      </CardHeader>
      <CardContent>
        {assignments.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            No roles assigned to this user. Assign a role to grant permissions.
          </p>
        ) : (
          <ul className="divide-y text-sm">
            {assignments.map((assignment) => (
              <li
                key={assignment.id}
                className="flex items-start justify-between gap-4 py-3 first:pt-0 last:pb-0"
              >
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <Link
                      href={orgPath(orgSlug, `/users/roles/${assignment.roleId}`)}
                      className="font-medium text-foreground hover:underline"
                    >
                      {assignment.roleName}
                    </Link>
                    <span className="font-mono text-xs text-muted-foreground">({assignment.roleCode})</span>
                    <Badge variant="outline" className="text-xs">
                      {SCOPE_TYPE_LABELS[assignment.scopeType]}
                    </Badge>
                  </div>
                  <p className="text-xs text-muted-foreground">
                    Scope: <span className="font-medium text-foreground">{assignment.scopeName}</span>
                    {assignment.scopeCode && assignment.scopeCode !== assignment.scopeName && (
                      <span className="ml-1 font-mono">({assignment.scopeCode})</span>
                    )}
                  </p>
                  <p className="text-xs text-muted-foreground">
                    Granted: <DateTimeText instant={assignment.grantedAt} timeZone={timeZone} />
                  </p>
                </div>
                {canRemove && (
                  <RevokeAssignmentButton
                    organizationId={organizationId}
                    accountId={accountId}
                    assignment={assignment}
                  />
                )}
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}

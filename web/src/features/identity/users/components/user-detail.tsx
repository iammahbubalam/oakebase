import { AlertCircleIcon } from "lucide-react";
import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { DateTimeText } from "@/components/patterns/datetime-text";
import type { LocationChoice } from "@/components/patterns/location-options";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { orgPath } from "@/lib/url/org-path";
import type { AssignmentRow } from "../../roles/mappers";
import { UserAssignments } from "../../roles/components/user-assignments";
import type { UserRow } from "../mappers";
import { USER_STATUS } from "../status";
import { UserActions } from "./user-actions.client";

export function UserDetail({
  user,
  organizationId,
  orgSlug,
  timeZone,
  canManage,
  canRevoke,
  canAssign = false,
  assignments = [],
  roles = [],
  orgUnits = [],
  canOrganization = false,
  locations = [],
}: {
  user: UserRow;
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  canManage: boolean;
  canRevoke: boolean;
  canAssign?: boolean;
  assignments?: AssignmentRow[];
  roles?: { id: string; code: string; name: string }[];
  orgUnits?: LocationChoice[];
  /** May the whole organization be chosen as the scope of a new assignment. */
  canOrganization?: boolean;
  locations?: LocationChoice[];
}) {
  const disabled = user.status === "DISABLED";

  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/users")} className="hover:underline">
          Users & roles
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{user.username}</span>
      </nav>
      <PageHeader title={user.displayName} />
      <div className="-mt-4 mb-4 flex items-center gap-2">
        <span className="font-mono text-sm">{user.username}</span>
        <StatusBadge {...USER_STATUS[user.status]} />
      </div>
      {canManage && user.manageable && (
        <div className="mb-6">
          <UserActions
            organizationId={organizationId}
            user={{
              id: user.id,
              username: user.username,
              displayName: user.displayName,
              disabled,
            }}
            canRevoke={canRevoke}
          />
        </div>
      )}
      {canManage && !user.manageable && (
        <div
          role="status"
          className="mb-6 flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
        >
          <AlertCircleIcon className="size-4" aria-hidden />
          This account holds permissions you do not hold, so you cannot change its password, status, sessions
          or roles.
        </div>
      )}
      {disabled && (
        <div
          role="status"
          className="mb-6 flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
        >
          <AlertCircleIcon className="size-4" aria-hidden />
          This account is disabled: the user cannot sign in until it is enabled again.
        </div>
      )}

      <div className="space-y-6">
        <DetailSection title="Account">
          <DetailField label="Username" value={user.username} mono />
          <DetailField label="Display name" value={user.displayName} />
          <DetailField label="Status" value={USER_STATUS[user.status].label} />
          {user.status === "LOCKED" && user.lockedUntil && (
            <DetailField
              label="Lock expires"
              value={<DateTimeText instant={user.lockedUntil} timeZone={timeZone} />}
            />
          )}
          <DetailField
            label="Last login"
            value={
              user.lastLoginAt ? <DateTimeText instant={user.lastLoginAt} timeZone={timeZone} /> : "Never"
            }
          />
        </DetailSection>

        <UserAssignments
          organizationId={organizationId}
          accountId={user.id}
          orgSlug={orgSlug}
          timeZone={timeZone}
          assignments={assignments}
          roles={roles}
          orgUnits={orgUnits}
          canOrganization={canOrganization}
          locations={locations}
          canAssign={canAssign}
          canRemove={canAssign && user.manageable}
        />
      </div>
    </>
  );
}

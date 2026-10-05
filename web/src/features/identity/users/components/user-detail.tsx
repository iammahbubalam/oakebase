import { AlertCircleIcon } from "lucide-react";
import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { orgPath } from "@/lib/url/org-path";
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
}: {
  user: UserRow;
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  canManage: boolean;
  canRevoke: boolean;
}) {
  const disabled = user.status === "DISABLED";

  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/users")} className="hover:underline">
          Users
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{user.username}</span>
      </nav>
      <PageHeader title={user.displayName} />
      <div className="-mt-4 mb-4 flex items-center gap-2">
        <span className="font-mono text-sm">{user.username}</span>
        <StatusBadge {...USER_STATUS[user.status]} />
      </div>
      {canManage && (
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
      {disabled && (
        <div
          role="status"
          className="mb-6 flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
        >
          <AlertCircleIcon className="size-4" aria-hidden />
          This account is disabled: the user cannot sign in until it is enabled again.
        </div>
      )}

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
          value={user.lastLoginAt ? <DateTimeText instant={user.lastLoginAt} timeZone={timeZone} /> : "Never"}
        />
      </DetailSection>
    </>
  );
}

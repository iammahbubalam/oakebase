import { LockIcon, PencilIcon, ShieldCheckIcon } from "lucide-react";
import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import type { RoleDetail as Detail } from "../mappers";
import { MODULE_PERMISSIONS, PERMISSION_MODULE_LABELS } from "../permissions";
import { ArchiveRoleButton } from "./role-actions.client";

export function RoleDetail({
  role,
  organizationId,
  orgSlug,
  canManage,
}: {
  role: Detail;
  organizationId: string;
  orgSlug: string;
  canManage: boolean;
}) {
  const isArchived = role.status === "ARCHIVED";
  const rolePermissionsSet = new Set(role.permissions);

  // Group permissions held by this role by module
  const heldByModule = MODULE_PERMISSIONS.map((group) => ({
    module: group.module,
    label: group.label,
    permissions: group.permissions.filter((p) => rolePermissionsSet.has(p.code)),
  })).filter((g) => g.permissions.length > 0);

  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/users")} className="hover:underline">
          Users & roles
        </Link>
        <span aria-hidden> / </span>
        <Link href={orgPath(orgSlug, "/users/roles")} className="hover:underline">
          Roles
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{role.code}</span>
      </nav>

      <PageHeader
        title={role.name}
        actions={
          <div className="flex items-center gap-2">
            {canManage && !role.systemRole && !isArchived && (
              <>
                <Link
                  href={orgPath(orgSlug, `/users/roles/${role.id}/edit`)}
                  className={buttonVariants({ size: "sm", variant: "outline" })}
                >
                  <PencilIcon data-icon="inline-start" />
                  Edit
                </Link>
                <ArchiveRoleButton organizationId={organizationId} roleId={role.id} roleName={role.name} />
              </>
            )}
          </div>
        }
      />

      <div className="-mt-4 mb-6 flex flex-wrap items-center gap-2">
        <span className="font-mono text-sm">{role.code}</span>
        {role.systemRole ? (
          <Badge variant="outline" className="border-primary/40 text-primary">
            <LockIcon className="size-3" data-icon="inline-start" />
            System role
          </Badge>
        ) : (
          <Badge variant="secondary">Custom role</Badge>
        )}
        <StatusBadge {...LIFECYCLE_STATUS[role.status]} />
      </div>

      {role.systemRole && (
        <div
          role="status"
          className="mb-6 flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
        >
          <ShieldCheckIcon className="size-4" aria-hidden />
          This is a system role. Built-in platform roles cannot be edited or archived.
        </div>
      )}

      {isArchived && (
        <div
          role="status"
          className="mb-6 flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
        >
          This role is archived. It cannot be granted to users unless activated again.
        </div>
      )}

      <div className="space-y-6">
        <div className="grid gap-6 lg:grid-cols-2">
          <DetailSection title="Overview">
            <DetailField label="Code" value={role.code} mono />
            <DetailField label="Name" value={role.name} />
            <DetailField label="Type" value={role.systemRole ? "System role" : "Custom role"} />
            <DetailField label="Status" value={role.status} />
          </DetailSection>

          <DetailSection title="Description & capabilities">
            <DetailField label="Permissions granted" value={`${role.permissions.length} capability(ies)`} />
            <DetailField label="Description" value={role.description ?? "No description provided."} />
          </DetailSection>
        </div>

        <div className="rounded-lg border bg-card p-6 shadow-xs">
          <div className="mb-4 flex items-center justify-between">
            <div>
              <h2 className="text-base font-semibold text-foreground">Granted permissions</h2>
              <p className="text-xs text-muted-foreground">
                Capabilities authorized for users holding this role.
              </p>
            </div>
            <Badge variant="secondary">{role.permissions.length} total</Badge>
          </div>

          <div className="space-y-6">
            {heldByModule.map((group) => (
              <div key={group.module} className="rounded-md border p-4">
                <h3 className="mb-3 text-sm font-semibold text-foreground">
                  {PERMISSION_MODULE_LABELS[group.module] ?? group.module}
                  <span className="ml-2 font-normal text-xs text-muted-foreground">
                    ({group.permissions.length})
                  </span>
                </h3>
                <div className="grid gap-2 sm:grid-cols-2">
                  {group.permissions.map((perm) => (
                    <div
                      key={perm.code}
                      className="rounded-md border border-border/70 bg-muted/30 p-2.5 text-sm"
                    >
                      <div className="flex items-center justify-between gap-1">
                        <span className="font-medium text-foreground">{perm.action}</span>
                        <span className="font-mono text-xs text-muted-foreground">{perm.code}</span>
                      </div>
                      <p className="mt-0.5 text-xs text-muted-foreground">{perm.description}</p>
                    </div>
                  ))}
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>
    </>
  );
}

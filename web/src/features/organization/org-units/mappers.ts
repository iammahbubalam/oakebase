import type { OrgUnitView } from "@/data/session/structure";
import type { LifecycleStatus } from "@/domain/lifecycle-status";

export type { OrgUnitView };

/** A unit of responsibility as a picker or a tree offers it. `kind` (REGION, AREA, SHOP…) is the business's word — shown, never branched on. */
export type OrgUnitOption = {
  id: string;
  code: string;
  name: string;
  label: string;
  kind: string;
  parentOrgUnitId: string | null;
  depth: number;
  status: LifecycleStatus;
};

/** Tree order, each level by name; a unit whose parent the caller cannot reach is a root. */
export function toOrgUnitOptions(views: readonly OrgUnitView[]): OrgUnitOption[] {
  const known = new Set(views.map((v) => v.id));
  const byParent = new Map<string | null, OrgUnitView[]>();
  for (const view of views) {
    const parent = view.parentOrgUnitId && known.has(view.parentOrgUnitId) ? view.parentOrgUnitId : null;
    byParent.set(parent, [...(byParent.get(parent) ?? []), view]);
  }
  const out: OrgUnitOption[] = [];
  const visit = (parent: string | null, depth: number, seen: ReadonlySet<string>) => {
    for (const view of (byParent.get(parent) ?? []).sort((a, b) => a.name.localeCompare(b.name))) {
      if (seen.has(view.id)) continue;
      out.push({
        id: view.id,
        code: view.code,
        name: view.name,
        label: `${view.name} (${view.code})`,
        kind: view.kind,
        parentOrgUnitId: view.parentOrgUnitId,
        depth,
        status: view.status,
      });
      visit(view.id, depth + 1, new Set([...seen, view.id]));
    }
  };
  visit(null, 0, new Set());
  return out;
}

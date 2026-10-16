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

/** One unit as the Org units screen shows and edits it. */
export type OrgUnitRow = OrgUnitOption & {
  version: number;
  parentName: string | null;
  /** Every unit inside this one, so a move can never offer a unit's own sub-units as its new parent. */
  descendantIds: readonly string[];
};

/** Tree order (as `toOrgUnitOptions`) with what the forms need. */
export function toOrgUnitRows(views: readonly OrgUnitView[]): OrgUnitRow[] {
  const byId = new Map(views.map((v) => [v.id, v]));
  const children = new Map<string, string[]>();
  for (const v of views) {
    if (v.parentOrgUnitId)
      children.set(v.parentOrgUnitId, [...(children.get(v.parentOrgUnitId) ?? []), v.id]);
  }
  const below = (id: string, seen = new Set<string>()): string[] =>
    (children.get(id) ?? []).flatMap((child) => {
      if (seen.has(child)) return []; // a malformed loop must not hang the page
      seen.add(child);
      return [child, ...below(child, seen)];
    });
  return toOrgUnitOptions(views).flatMap((option) => {
    const view = byId.get(option.id);
    if (!view) return [];
    return [
      {
        ...option,
        version: view.version,
        parentName: view.parentOrgUnitId ? (byId.get(view.parentOrgUnitId)?.name ?? null) : null,
        descendantIds: below(view.id),
      },
    ];
  });
}

/** A list-filter's options: every unit the caller reads, in tree order (a filter by a unit covers everything beneath it). */
export function orgUnitFilterOptions(units: readonly OrgUnitOption[]): { value: string; label: string }[] {
  return units.map((u) => ({ value: u.id, label: u.label }));
}

/** `BRANCH` → "Branch": the business's own word, made readable. Display only — nothing branches on it. */
export function kindLabel(kind: string): string {
  const text = kind.trim().toLowerCase().replaceAll("_", " ");
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** The name of the unit stamped on a record, when it is known and readable. */
export function orgUnitNameOf(
  names: Readonly<Record<string, string>>,
  orgUnitId: string | null,
): string | null {
  return (orgUnitId && names[orgUnitId]) || null;
}

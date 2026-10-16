import type { LocationChoice } from "@/components/patterns/location-options";
import { offer, type Capability } from "@/domain/access";
import type { LocationView } from "@/data/session/structure";
import type { LifecycleStatus } from "@/domain/lifecycle-status";

export type { LocationView };

/**
 * A place as a picker, a filter or a tree offers it. Behaviour keys on `capabilities` (and `usage` for the system in-transit
 * place), never on `typeCode`, which is the business's own word and only displayed (backend rule 20, guide §2).
 */
export type LocationOption = {
  id: string;
  code: string;
  name: string;
  /** `Name (CODE)` — the one wording everywhere a place is chosen. */
  label: string;
  /** The business's own word for it (Shop, Depot, Showroom…). Display only. */
  typeCode: string | null;
  capabilities: readonly string[];
  parentLocationId: string | null;
  /** The org unit that is responsible for it (own, else inherited), as the server resolved it. */
  orgUnitId: string | null;
  /** Nesting level in the (reach-filtered) tree: 0 for a top-level place. For indenting only. */
  depth: number;
  status: LifecycleStatus;
  /** The system "In transit" place: never offered, never edited. */
  system: boolean;
};

export function toLocationOption(view: LocationView, depth = 0): LocationOption {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    label: `${view.name} (${view.code})`,
    typeCode: view.typeCode,
    capabilities: view.capabilities,
    parentLocationId: view.parentLocationId,
    orgUnitId: view.effectiveOrgUnitId,
    depth,
    status: view.status,
    system: view.usage === "TRANSIT",
  };
}

/**
 * Tree order: a place, then its sub-places, each level by name. The lists are filtered to what the caller reaches, so a place whose
 * parent is not in the list is a root here (the caller reaches it but not what holds it).
 */
export function toLocationOptions(views: readonly LocationView[]): LocationOption[] {
  const byParent = new Map<string | null, LocationView[]>();
  const known = new Set(views.map((v) => v.id));
  for (const view of views) {
    const parent = view.parentLocationId && known.has(view.parentLocationId) ? view.parentLocationId : null;
    byParent.set(parent, [...(byParent.get(parent) ?? []), view]);
  }
  const out: LocationOption[] = [];
  const visit = (parent: string | null, depth: number, seen: ReadonlySet<string>) => {
    for (const view of (byParent.get(parent) ?? []).sort((a, b) => a.name.localeCompare(b.name))) {
      if (seen.has(view.id)) continue; // a malformed loop would otherwise never end
      out.push(toLocationOption(view, depth));
      visit(view.id, depth + 1, new Set([...seen, view.id]));
    }
  };
  visit(null, 0, new Set());
  return out;
}

/** Places that may be offered for a new document: active, not the system place, optionally with one capability. */
export function selectableLocations(
  options: readonly LocationOption[],
  capability?: Capability,
): LocationOption[] {
  return options.filter(
    (o) =>
      o.status === "ACTIVE" && !o.system && (capability === undefined || o.capabilities.includes(capability)),
  );
}

/** A list-filter's options: every place the caller reaches except the system in-transit one, in tree order. */
export function locationFilterOptions(
  options: readonly LocationOption[],
): { value: string; label: string }[] {
  return options.filter((o) => !o.system).map((o) => ({ value: o.id, label: o.label }));
}

/**
 * The places for a "which place" select on a form that needs a capability (sell, receive, hold stock) from a person who needs a
 * permission there (rule 18, guide §3.3): a place the person may not use is left out and never mentioned; a place they may use
 * but that is not set up for it stays in the list **disabled with the reason**, because the fix is in Locations.
 */
export function locationChoices(
  options: readonly LocationOption[],
  rule: { capability: Capability; notSetUp: string; permitted: (locationId: string) => boolean },
): LocationChoice[] {
  return selectableLocations(options).flatMap((place) => {
    const shown = offer(rule.permitted(place.id), place.capabilities.includes(rule.capability));
    if (shown === "hidden") return [];
    const choice: LocationChoice = { id: place.id, label: place.label, depth: place.depth };
    return [shown === "not-set-up" ? { ...choice, disabledReason: rule.notSetUp } : choice];
  });
}

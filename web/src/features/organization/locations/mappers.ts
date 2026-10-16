import type { LocationChoice } from "@/components/patterns/location-options";
import { offer, type Capability } from "@/domain/access";
import type { LocationView, OrgUnitView } from "@/data/session/structure";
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

/** Whether any place in a form's list can actually be chosen (a disabled one cannot). */
export function hasUsablePlace(choices: readonly LocationChoice[]): boolean {
  return choices.some((choice) => choice.disabledReason === undefined);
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

type Address = LocationView["address"];

/** "12 Mirpur Road, Dhaka" — the filled-in parts of an address, in reading order. */
export function addressSummary(address: Address): string {
  return [address.line1, address.line2, address.city, address.district, address.postalCode, address.country]
    .map((part) => part?.trim())
    .filter(Boolean)
    .join(", ");
}

/** One place as the Locations screen shows and edits it: the picker fields plus everything the form needs. */
export type LocationRow = LocationOption & {
  typeId: string | null;
  /** The org unit this place is *set* to (null = it takes its container's). */
  operatedByOrgUnitId: string | null;
  /** The name of the unit responsible in effect (own, else inherited), for display. */
  orgUnitName: string | null;
  /** The place it sits inside, for display. */
  parentLabel: string | null;
  address: Address;
  phone: string | null;
  email: string | null;
  version: number;
  /** Everything inside this place, so a move can never offer a place's own sub-places as its new parent. */
  descendantIds: readonly string[];
};

/** Tree order (as `toLocationOptions`), with the names of the org units joined in. */
export function toLocationRows(
  views: readonly LocationView[],
  orgUnits: readonly Pick<OrgUnitView, "id" | "name">[],
): LocationRow[] {
  const byId = new Map(views.map((v) => [v.id, v]));
  const unitName = new Map(orgUnits.map((u) => [u.id, u.name]));
  const children = new Map<string, string[]>();
  for (const v of views) {
    if (v.parentLocationId)
      children.set(v.parentLocationId, [...(children.get(v.parentLocationId) ?? []), v.id]);
  }
  const below = (id: string, seen = new Set<string>()): string[] =>
    (children.get(id) ?? []).flatMap((child) => {
      if (seen.has(child)) return []; // a malformed loop must not hang the page
      seen.add(child);
      return [child, ...below(child, seen)];
    });
  return toLocationOptions(views).flatMap((option) => {
    const view = byId.get(option.id);
    if (!view) return [];
    return [
      {
        ...option,
        typeId: view.locationTypeId,
        operatedByOrgUnitId: view.operatedByOrgUnitId,
        orgUnitName: view.effectiveOrgUnitId ? (unitName.get(view.effectiveOrgUnitId) ?? null) : null,
        parentLabel: view.parentLocationId ? (byId.get(view.parentLocationId)?.name ?? null) : null,
        address: view.address,
        phone: view.phone,
        email: view.email,
        version: view.version,
        descendantIds: below(view.id),
      },
    ];
  });
}

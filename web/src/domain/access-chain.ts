/**
 * The container chain of a place: what a grant would have to sit on to cover it (guide §3.2).
 * Pure and small on purpose — the one place that knows the shape of the tree.
 *
 * A location is covered by: itself, the locations above it, **its effective org unit** (its own, else the
 * nearest ancestor location's — the server has already resolved it), that unit's ancestors, then the organization.
 * Never sideways, never from below.
 */

export type Structure = {
  organizationId: string;
  locations: ReadonlyMap<string, { parentLocationId: string | null; effectiveOrgUnitId: string | null }>;
  orgUnits: ReadonlyMap<string, { parentOrgUnitId: string | null }>;
};

/** A node a grant can sit on, written `TYPE:id`. */
export type ChainNode = `ORG_UNIT:${string}` | `LOCATION:${string}` | `ORGANIZATION:${string}`;

export type Chain = {
  nodes: ReadonlySet<ChainNode>;
  /** False when a link was missing, looped or too deep: a grant we could not rule out may still cover the place. */
  complete: boolean;
};

/** The backend caps location and org-unit trees at 12 levels (`LOCATION.TOO_DEEP`); a little slack, then stop. */
const MAX_DEPTH = 16;

export function locationChain(
  structure: Structure,
  locationId: string,
  stampedOrgUnitId: string | null | undefined,
): Chain {
  const nodes = new Set<ChainNode>([`LOCATION:${locationId}`, `ORGANIZATION:${structure.organizationId}`]);
  let complete = true;
  const orgUnitStarts: string[] = [];

  let current: string | null = locationId;
  const seen = new Set<string>();
  for (let depth = 0; current !== null; depth += 1) {
    const edge = structure.locations.get(current);
    if (!edge || seen.has(current) || depth >= MAX_DEPTH) {
      complete = false;
      // The document's stamp is only a fallback for a place we cannot see in the structure (the server walks the
      // current structure; guide §3.2) — it still may not be used to rule anything out, hence not complete.
      if (!edge && current === locationId && stampedOrgUnitId) orgUnitStarts.push(stampedOrgUnitId);
      break;
    }
    seen.add(current);
    nodes.add(`LOCATION:${current}`);
    if (edge.effectiveOrgUnitId) orgUnitStarts.push(edge.effectiveOrgUnitId);
    current = edge.parentLocationId;
  }

  for (const start of orgUnitStarts) {
    if (!orgUnitWalk(structure, start, nodes)) complete = false;
  }
  return { nodes, complete };
}

export function orgUnitChain(structure: Structure, orgUnitId: string): Chain {
  const nodes = new Set<ChainNode>([`ORGANIZATION:${structure.organizationId}`]);
  const complete = orgUnitWalk(structure, orgUnitId, nodes);
  return { nodes, complete };
}

/** Adds the unit and every unit above it; false when a link is missing, loops or runs too deep. */
function orgUnitWalk(structure: Structure, startId: string, nodes: Set<ChainNode>): boolean {
  const seen = new Set<string>();
  let current: string | null = startId;
  for (let depth = 0; current !== null; depth += 1) {
    const edge = structure.orgUnits.get(current);
    if (!edge || seen.has(current) || depth >= MAX_DEPTH) return false;
    seen.add(current);
    nodes.add(`ORG_UNIT:${current}`);
    current = edge.parentOrgUnitId;
  }
  return true;
}

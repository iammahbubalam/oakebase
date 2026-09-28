/**
 * Query keys (rule D5). Every cached read starts with where it belongs:
 * - `["org", organizationId, …]` for anything inside an organization — switching organization or
 *   invalidating "everything of this company" is one prefix, and one company's rows can never be
 *   served under another's key;
 * - `["global", …]` for the few lists shared by every organization (units of measure, tax codes).
 * Areas build their key factories on these two; a bare `["products"]` does not type-check where a
 * query helper expects an {@link AppQueryKey}.
 */
export type OrgKey = readonly ["org", string, ...unknown[]];
export type GlobalKey = readonly ["global", ...unknown[]];
export type AppQueryKey = OrgKey | GlobalKey;

export function orgKey<const T extends readonly unknown[]>(organizationId: string, ...parts: T) {
  return ["org", organizationId, ...parts] as const;
}

export function globalKey<const T extends readonly unknown[]>(...parts: T) {
  return ["global", ...parts] as const;
}

import "server-only";
import { loadStructureViews } from "@/data/session/structure";
import { toLocationOptions, type LocationOption } from "./mappers";

/**
 * Every place the caller may read, in tree order (archived and the system in-transit place included: the structure screens
 * show them; pickers narrow with `selectableLocations`). Shares the request's cached read with the permission check.
 */
export async function loadLocationOptions(organizationId: string): Promise<LocationOption[]> {
  const { locations } = await loadStructureViews(organizationId);
  return toLocationOptions(locations);
}

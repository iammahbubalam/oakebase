import "server-only";
import { loadStructureViews } from "@/data/session/structure";
import type { Session } from "@/domain/access";
import { ApiError } from "@/data/api/errors";
import { loadLocationTypes } from "../location-types/loaders";
import { buildLocationsScreen, type LocationsScreen } from "./screen";
import { toLocationOptions, type LocationOption } from "./mappers";

/**
 * Every place the caller may read, in tree order (archived and the system in-transit place included: the structure screens
 * show them; pickers narrow with `selectableLocations`). Shares the request's cached read with the permission check.
 */
export async function loadLocationOptions(organizationId: string): Promise<LocationOption[]> {
  const { locations } = await loadStructureViews(organizationId);
  return toLocationOptions(locations);
}

/**
 * The Locations screen: the two lists the permission check already read (one fetch per request) plus the location types.
 * A person who may read places but not types still gets the screen — the type choice is then simply empty.
 */
export async function loadLocationsScreen(
  session: Session,
  organizationId: string,
): Promise<LocationsScreen> {
  const [structure, types] = await Promise.all([
    loadStructureViews(organizationId),
    loadLocationTypes(organizationId).catch((error: unknown) => {
      if (error instanceof ApiError && (error.category === "forbidden" || error.category === "not_found"))
        return [];
      throw error;
    }),
  ]);
  return buildLocationsScreen(session, organizationId, { ...structure, types });
}

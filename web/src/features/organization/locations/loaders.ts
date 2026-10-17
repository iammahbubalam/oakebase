import "server-only";
import type { LocationChoice } from "@/components/patterns/location-options";
import { serverApi, unwrap } from "@/data/api/server";
import { loadStructureViews } from "@/data/session/structure";
import type { Capability, Session } from "@/domain/access";
import { ApiError } from "@/data/api/errors";
import { loadLocationTypes } from "../location-types/loaders";
import { buildLocationsScreen, type LocationsScreen } from "./screen";
import { locationChoices, toLocationOptions, type LocationOption } from "./mappers";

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

/**
 * The places for a "which place" select on a document form: the two keys (permitted ∧ able, disabled-with-reason when not able).
 * The abilities come from the structure read, which follows a person's grants of any permission at a place (B-008: a person who acts
 * only at one shop reads that shop). Someone whose grants are all organization-wide and unrelated to structure reads no place at
 * all, so then the places come from the stock picker instead (`GET /inventory/locations`: every place that holds stock which the
 * person may see), with no ability information — the server still refuses a place that cannot do the thing, and the form shows
 * that on the place field.
 */
export async function loadPlaceChoices(
  organizationId: string,
  rule: { capability: Capability; notSetUp: string; permitted: (locationId: string) => boolean },
): Promise<LocationChoice[]> {
  const options = await loadLocationOptions(organizationId).catch(() => []);
  if (options.length > 0) return locationChoices(options, rule);
  const picker = await unwrap(
    serverApi.GET("/api/v1/inventory/locations", { params: { query: { organizationId } } }),
  ).catch(() => []);
  return picker
    .filter((place) => rule.permitted(place.id))
    .map((place) => ({ id: place.id, label: `${place.name} (${place.code})` }));
}

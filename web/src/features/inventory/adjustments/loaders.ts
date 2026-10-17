import "server-only";
import type { LocationChoice } from "@/components/patterns/location-options";
import type { Session } from "@/domain/access";
import { loadPlaceChoices } from "@/features/organization/server";
import { canAdjustAt } from "./policies";

/**
 * The places this user may adjust for the adjustment form (products are searched as typed).
 * The places follow the two keys (rule 18): see `loadPlaceChoices` — a place not set up to hold stock is shown disabled with the
 * reason, and a person who reads no place at all (only organization-wide grants, B-008) gets the stock picker's places.
 */
export async function loadAdjustmentReferences(
  session: Session,
  organizationId: string,
): Promise<{ locations: LocationChoice[] }> {
  const locations = await loadPlaceChoices(organizationId, {
    capability: "HOLD_STOCK",
    notSetUp: "isn't set up to hold stock",
    permitted: (locationId) => canAdjustAt(session, organizationId, locationId),
  });
  return { locations };
}

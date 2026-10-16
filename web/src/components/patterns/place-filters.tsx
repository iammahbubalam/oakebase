import { SelectFilter } from "./select-filter.client";

type Option = { value: string; label: string };

/**
 * The two ways to narrow a document list by structure: one place, or everything one org unit is responsible for (the unit and all
 * beneath it). The org-unit filter appears only when the person can read some units. Both live in the URL, like every filter (rule D4).
 */
export function PlaceFilters({
  places,
  orgUnits,
  locationId,
  orgUnitId,
}: {
  places: readonly Option[];
  orgUnits: readonly Option[];
  locationId: string | undefined;
  orgUnitId: string | undefined;
}) {
  return (
    <>
      <SelectFilter label="Place" param="locationId" value={locationId} options={[...places]} />
      {orgUnits.length > 0 && (
        <SelectFilter label="Org unit" param="orgUnitId" value={orgUnitId} options={[...orgUnits]} />
      )}
    </>
  );
}

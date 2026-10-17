import * as z from "zod/mini";
import type { components } from "@/generated/schema";

type SetAddressPointRequest = components["schemas"]["SetAddressPointRequest"];
type GeoPointView = components["schemas"]["GeoPointView"];
export type PointSourceCode = SetAddressPointRequest["source"];

/**
 * A place being entered on a form: two coordinates, how they were captured, and the phone's accuracy when it gave one. All
 * text, like every number the form holds. An empty draft means "no location" — for a form where the location is optional
 * (a new address) that is valid; where it is the whole point (setting a location) the form says so.
 */
export type PointDraft = {
  latitude: string;
  longitude: string;
  source: PointSourceCode | "";
  /** Metres, only for a location taken from a phone. */
  accuracyMeters: string;
};

export const EMPTY_POINT_DRAFT: PointDraft = { latitude: "", longitude: "", source: "", accuracyMeters: "" };

export const isEmptyDraft = (draft: PointDraft) =>
  draft.latitude.trim() === "" && draft.longitude.trim() === "";

/** The server's bounds, so a typo is said at the field instead of costing a round trip (the server still has the last word). */
const COORDINATE = /^-?\d{1,3}(\.\d{1,20})?$/;
const ACCURACY = /^\d{1,6}(\.\d{1,10})?$/;

/** One problem with a draft, in words, or `null` when it is fine. */
export function pointDraftProblem(
  draft: PointDraft,
): { field: "latitude" | "longitude"; message: string } | null {
  if (isEmptyDraft(draft)) return null;
  const lat = draft.latitude.trim();
  const lng = draft.longitude.trim();
  if (lat === "") return { field: "latitude", message: "Enter the latitude too." };
  if (lng === "") return { field: "longitude", message: "Enter the longitude too." };
  if (!COORDINATE.test(lat) || Math.abs(Number(lat)) > 90)
    return { field: "latitude", message: "Latitude is a number between -90 and 90." };
  if (!COORDINATE.test(lng) || Math.abs(Number(lng)) > 180)
    return { field: "longitude", message: "Longitude is a number between -180 and 180." };
  if (Number(lat) === 0 && Number(lng) === 0)
    return {
      field: "latitude",
      message: "0, 0 is not a real place. Leave the location empty until you have one.",
    };
  return null;
}

export const pointDraftSchema = z.object({
  latitude: z.string(),
  longitude: z.string(),
  source: z.enum(["", "MANUAL", "DEVICE", "MAP", "LINK"]),
  accuracyMeters: z.string(),
});

/** The request for a draft: nothing when it is empty; a location typed by hand when no source was recorded. */
export function toPointRequest(draft: PointDraft): SetAddressPointRequest | undefined {
  if (isEmptyDraft(draft)) return undefined;
  const accuracy = draft.accuracyMeters.trim();
  return {
    latitude: draft.latitude.trim(),
    longitude: draft.longitude.trim(),
    source: draft.source === "" ? "MANUAL" : draft.source,
    accuracyMeters: draft.source === "DEVICE" && ACCURACY.test(accuracy) ? accuracy : undefined,
  };
}

/** The saved location as a draft, to correct it. */
export function draftFromPoint(point: GeoPointView | null | undefined): PointDraft {
  if (!point) return { ...EMPTY_POINT_DRAFT };
  return {
    latitude: point.latitude,
    longitude: point.longitude,
    source: point.source,
    accuracyMeters: point.accuracyMeters ?? "",
  };
}

export const POINT_SOURCE_LABELS: Record<PointSourceCode, string> = {
  MANUAL: "typed",
  DEVICE: "taken from a phone",
  MAP: "picked on the map",
  LINK: "read from a map link",
};

"use client"; // typing, pasting, the device's location and a map: all in the browser

import { CrosshairIcon, MapIcon } from "lucide-react";
import dynamic from "next/dynamic";
import { useState } from "react";
import { FormField } from "@/components/patterns/form-field";
import { OpenInMaps } from "@/components/patterns/open-in-maps";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { PositionError, currentPosition } from "@/lib/geo/current-position";
import { parsePointText } from "@/lib/geo/parse-point";
import { EMPTY_POINT_DRAFT, isEmptyDraft, pointDraftProblem, type PointDraft } from "@/lib/geo/point-draft";

/** The map and its styles are fetched only when someone opens the picker, so a page that never uses it never pays for it. */
const MapPointPicker = dynamic(() => import("./map-point-picker.client"), {
  ssr: false,
  loading: () => <p className="text-sm text-muted-foreground">Loading the map…</p>,
});

/**
 * Enter where a place is, any of four ways (all free, no key): type the two coordinates; paste coordinates or a Google Maps link;
 * take the phone's own location (the browser asks first and reports how close it is — check it, then save); or click on a map.
 * Whatever is used, the form holds one `PointDraft` and records how it was captured. Nothing here saves: the form around it does,
 * and the server has the last word (`CUSTOMER.GEO_POINT_INVALID`). A location that is not known is left empty — never 0, 0.
 */
export function PointInput({
  value,
  onChange,
  errors,
  allowClear = true,
}: {
  value: PointDraft;
  onChange: (next: PointDraft) => void;
  /** The server's or the form's words for each half, shown at its field. */
  errors?: { latitude?: string; longitude?: string };
  allowClear?: boolean;
}) {
  const [pasted, setPasted] = useState("");
  const [pasteProblem, setPasteProblem] = useState<string | null>(null);
  const [finding, setFinding] = useState(false);
  const [positionNote, setPositionNote] = useState<string | null>(null);
  const [mapOpen, setMapOpen] = useState(false);

  const local = pointDraftProblem(value);
  const known =
    !isEmptyDraft(value) && local === null ? { latitude: value.latitude, longitude: value.longitude } : null;

  function apply(text: string, final: boolean) {
    setPasted(text);
    if (text.trim() === "") return setPasteProblem(null);
    const result = parsePointText(text);
    if (result.ok) {
      setPasteProblem(null);
      setPositionNote(null);
      onChange({ ...result.point, accuracyMeters: "" });
    } else if (final) {
      setPasteProblem(result.message);
    }
  }

  async function findMyLocation() {
    setFinding(true);
    setPositionNote(null);
    try {
      const position = await currentPosition();
      onChange({ ...position, source: "DEVICE" });
      setPasteProblem(null);
      setPositionNote(
        `Found the device within about ${Math.round(Number(position.accuracyMeters))} m. Check it, then save.`,
      );
    } catch (error) {
      setPositionNote(
        error instanceof PositionError ? error.message : "The device could not tell where it is.",
      );
    } finally {
      setFinding(false);
    }
  }

  return (
    <div className="grid gap-4">
      <div className="grid gap-4 sm:grid-cols-2">
        <FormField
          label="Latitude"
          error={errors?.latitude ?? (local?.field === "latitude" ? local.message : undefined)}
        >
          {(field) => (
            <Input
              {...field}
              inputMode="decimal"
              autoComplete="off"
              placeholder="23.780600"
              value={value.latitude}
              onChange={(e) =>
                onChange({ ...value, latitude: e.target.value, source: "MANUAL", accuracyMeters: "" })
              }
            />
          )}
        </FormField>
        <FormField
          label="Longitude"
          error={errors?.longitude ?? (local?.field === "longitude" ? local.message : undefined)}
        >
          {(field) => (
            <Input
              {...field}
              inputMode="decimal"
              autoComplete="off"
              placeholder="90.415000"
              value={value.longitude}
              onChange={(e) =>
                onChange({ ...value, longitude: e.target.value, source: "MANUAL", accuracyMeters: "" })
              }
            />
          )}
        </FormField>
      </div>

      <FormField
        label="Paste coordinates or a map link"
        description="For example 23.7806, 90.4150 — or the address from Google Maps."
        error={pasteProblem ?? undefined}
      >
        {(field) => (
          <Input
            {...field}
            autoComplete="off"
            value={pasted}
            onChange={(e) => apply(e.target.value, false)}
            onBlur={(e) => apply(e.target.value, true)}
          />
        )}
      </FormField>

      <div className="flex flex-wrap items-center gap-2">
        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={finding}
          onClick={() => void findMyLocation()}
        >
          <CrosshairIcon data-icon="inline-start" />
          {finding ? "Finding the location…" : "Use my current location"}
        </Button>
        <Button
          type="button"
          variant="outline"
          size="sm"
          aria-expanded={mapOpen}
          onClick={() => setMapOpen((open) => !open)}
        >
          <MapIcon data-icon="inline-start" />
          {mapOpen ? "Hide the map" : "Pick on a map"}
        </Button>
        {allowClear && !isEmptyDraft(value) && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={() => {
              onChange({ ...EMPTY_POINT_DRAFT });
              setPasted("");
              setPositionNote(null);
              setPasteProblem(null);
            }}
          >
            Remove the location
          </Button>
        )}
        <OpenInMaps point={known} label="Check in Maps" />
      </div>
      {positionNote && (
        <p role="status" className="text-sm text-muted-foreground">
          {positionNote}
        </p>
      )}

      {mapOpen && (
        <MapPointPicker
          value={known}
          onPick={(latitude, longitude) => {
            setPositionNote(null);
            onChange({ latitude, longitude, source: "MAP", accuracyMeters: "" });
          }}
        />
      )}
    </div>
  );
}

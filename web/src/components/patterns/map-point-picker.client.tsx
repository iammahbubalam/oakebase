"use client"; // a map in the browser: Leaflet touches `window`, so this file is only ever loaded on demand

import "leaflet/dist/leaflet.css";
import L from "leaflet";
import { useEffect, useRef } from "react";

/** Where the map opens when nothing is chosen yet: the middle of Dhaka. */
const START: [number, number] = [23.8103, 90.4125];

/**
 * Pick a place by clicking on an OpenStreetMap map (free, no key; the tiles come from OpenStreetMap's own server and the credit
 * line below is required by their terms). A click puts the marker there and reports the place to six decimals. The marker is
 * drawn, not an image, so no icon files are needed. Loaded only when a person opens the picker (see `PointInput`), so the
 * map's code and styles never weigh on a page that does not use it.
 */
export default function MapPointPicker({
  value,
  onPick,
}: {
  value: { latitude: string; longitude: string } | null;
  onPick: (latitude: string, longitude: string) => void;
}) {
  const container = useRef<HTMLDivElement>(null);
  const map = useRef<L.Map | null>(null);
  const marker = useRef<L.CircleMarker | null>(null);
  const report = useRef(onPick);
  const initial = useRef(value);
  useEffect(() => {
    report.current = onPick;
  });

  useEffect(() => {
    if (!container.current) return;
    const opening = initial.current;
    const start = opening
      ? ([Number(opening.latitude), Number(opening.longitude)] as [number, number])
      : START;
    const created = L.map(container.current, { center: start, zoom: opening ? 16 : 11 });
    L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      maxZoom: 19,
      attribution: "© OpenStreetMap contributors",
    }).addTo(created);
    created.on("click", (event: L.LeafletMouseEvent) => {
      report.current(event.latlng.lat.toFixed(6), event.latlng.lng.toFixed(6));
    });
    map.current = created;
    return () => {
      created.remove();
      map.current = null;
      marker.current = null;
    };
    // The map is built once, where the place already was; later changes of the value only move the marker (below).
  }, []);

  useEffect(() => {
    const current = map.current;
    if (!current) return;
    marker.current?.remove();
    marker.current = null;
    if (!value) return;
    const at: [number, number] = [Number(value.latitude), Number(value.longitude)];
    if (Number.isNaN(at[0]) || Number.isNaN(at[1])) return;
    marker.current = L.circleMarker(at, { radius: 9, weight: 3, fillOpacity: 0.6 }).addTo(current);
    current.panTo(at);
  }, [value]);

  return (
    <div
      ref={container}
      role="application"
      aria-label="Map: click to choose the place"
      className="h-72 w-full overflow-hidden rounded-md border"
    />
  );
}

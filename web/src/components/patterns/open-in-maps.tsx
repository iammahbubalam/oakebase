import { MapPinIcon } from "lucide-react";
import { googleMapsUrl } from "@/lib/geo/maps-link";

/**
 * "Open in Maps": the link a delivery man taps to land in the Google Maps app (or the website on a computer). Nothing is shown when
 * the place is not known — a missing pin is not a broken link. The pin is address data: show it only where the address itself is
 * already shown to the same person (the server sends `deliveryPoint` only to people who may read customers).
 */
export function OpenInMaps({
  point,
  label = "Open in Maps",
}: {
  point: { latitude: string; longitude: string } | null | undefined;
  label?: string;
}) {
  if (!point) return null;
  return (
    <a
      href={googleMapsUrl(point)}
      target="_blank"
      rel="noopener noreferrer"
      className="inline-flex items-center gap-1 text-sm underline-offset-4 hover:underline"
    >
      <MapPinIcon className="size-3.5" aria-hidden />
      {label}
    </a>
  );
}

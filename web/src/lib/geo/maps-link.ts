/**
 * The link that opens a place in the Google Maps app on a phone (or the website on a computer). It needs no key and nothing is
 * sent to Google by our server — the person's own device follows the link (core plan 31 / B-010).
 */
export function googleMapsUrl(point: { latitude: string; longitude: string }): string {
  return `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(`${point.latitude},${point.longitude}`)}`;
}

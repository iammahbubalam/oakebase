/**
 * Reading a place off what a person typed or pasted (core plan 31 / B-010). Pure: no network, no browser.
 *
 * Accepts, as coordinates (`MANUAL`): `23.7806, 90.4150`, `23.7806 90.4150`, `23.7806;90.4150`, with an optional `°` after each number.
 * And, as a link (`LINK`) the address-bar form of a Google Maps page: `…/@23.7806,90.4150,17z`, `…?q=23.7806,90.4150`
 * (also `query=`, `ll=`, `center=`, `destination=`, `daddr=`) and `…!3d23.7806!4d90.4150`. A short link (`maps.app.goo.gl/…`,
 * `goo.gl/maps/…`) carries no coordinates and cannot be resolved without asking Google — the person is told to paste the coordinates.
 *
 * Latitude is -90..90, longitude -180..180, and exactly (0, 0) is refused — it is the usual sign of "no location yet", and the
 * server refuses it too (`CUSTOMER.GEO_POINT_INVALID`). The result is written to six decimals (about 11 cm).
 */
export type PointSource = "MANUAL" | "LINK";
export type ParsedPoint = { latitude: string; longitude: string; source: PointSource };

export type PointProblem = "EMPTY" | "NOT_COORDINATES" | "SHORT_LINK" | "OUT_OF_RANGE" | "NULL_ISLAND";
export type ParseResult =
  { ok: true; point: ParsedPoint } | { ok: false; problem: PointProblem; message: string };

export const POINT_PROBLEM_MESSAGES: Record<PointProblem, string> = {
  EMPTY: "Enter the coordinates, or paste a Google Maps link.",
  NOT_COORDINATES:
    "Could not find coordinates there. Write them as latitude, longitude — for example 23.7806, 90.4150.",
  SHORT_LINK:
    "A short link cannot be read here. Open it, copy the address from the browser's address bar, or paste the coordinates.",
  OUT_OF_RANGE: "Latitude must be between -90 and 90, and longitude between -180 and 180.",
  NULL_ISLAND: "0, 0 is not a real place. Leave the location empty until you have one.",
};

const NUMBER = String.raw`-?\d{1,3}(?:\.\d+)?`;
const PAIR = new RegExp(String.raw`^\s*(${NUMBER})\s*°?\s*[,;\s]\s*(${NUMBER})\s*°?\s*$`);
const AT = new RegExp(String.raw`@(${NUMBER}),(${NUMBER})`);
const QUERY = new RegExp(
  String.raw`[?&](?:q|query|ll|center|destination|daddr)=(${NUMBER})(?:,|%2C)\s*(${NUMBER})`,
  "i",
);
const DATA = new RegExp(String.raw`!3d(${NUMBER})!4d(${NUMBER})`);
const SHORT_LINK = /(?:maps\.app\.goo\.gl|goo\.gl\/maps|g\.co\/kgs)/i;

function problem(kind: PointProblem): ParseResult {
  return { ok: false, problem: kind, message: POINT_PROBLEM_MESSAGES[kind] };
}

/** Checks the range and writes the pair; `NaN` cannot reach here (the patterns only match numbers). */
function point(lat: string, lng: string, source: PointSource): ParseResult {
  const latitude = Number(lat);
  const longitude = Number(lng);
  if (Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return problem("OUT_OF_RANGE");
  const written = { latitude: latitude.toFixed(6), longitude: longitude.toFixed(6) };
  // Judged as written: 0.0000001, 0 would go out as 0.000000, 0.000000 — the very pair the server refuses.
  if (Number(written.latitude) === 0 && Number(written.longitude) === 0) return problem("NULL_ISLAND");
  return { ok: true, point: { ...written, source } };
}

export function parsePointText(text: string): ParseResult {
  const value = text.trim();
  if (value === "") return problem("EMPTY");
  const pair = PAIR.exec(value);
  if (pair) return point(pair[1]!, pair[2]!, "MANUAL");
  const link = AT.exec(value) ?? DATA.exec(value) ?? QUERY.exec(value);
  if (link) return point(link[1]!, link[2]!, "LINK");
  if (SHORT_LINK.test(value)) return problem("SHORT_LINK");
  return problem("NOT_COORDINATES");
}

/**
 * The device's own location through the browser's built-in Geolocation API — free, no key, and the person is asked. It needs a
 * secure page (https; `localhost` counts) and the person's permission. Never resolves to a guess: when there is no fix, it
 * rejects with a reason, and the caller leaves the location empty (never 0, 0).
 */
export type PositionProblem = "UNSUPPORTED" | "INSECURE" | "DENIED" | "UNAVAILABLE" | "TIMEOUT";

export const POSITION_PROBLEM_MESSAGES: Record<PositionProblem, string> = {
  UNSUPPORTED: "This browser cannot share its location. Type the coordinates or pick the place on the map.",
  INSECURE:
    "The browser shares its location only on secure (https) pages. Type the coordinates or pick the place on the map.",
  DENIED: "Location is switched off for this site. Allow it in the browser, or type the coordinates instead.",
  UNAVAILABLE: "The device could not tell where it is. Move to an open area, or type the coordinates.",
  TIMEOUT: "Finding the location took too long. Try again, or type the coordinates.",
};

export class PositionError extends Error {
  readonly problem: PositionProblem;
  constructor(problem: PositionProblem) {
    super(POSITION_PROBLEM_MESSAGES[problem]);
    this.name = "PositionError";
    this.problem = problem;
  }
}

export type DevicePosition = {
  /** Six decimals, like every saved place. */
  latitude: string;
  longitude: string;
  /** Metres, one decimal: the radius the device says it is within. */
  accuracyMeters: string;
};

const TIMEOUT_MS = 15_000;

export function currentPosition(): Promise<DevicePosition> {
  if (typeof navigator === "undefined" || !navigator.geolocation)
    return Promise.reject(new PositionError("UNSUPPORTED"));
  if (typeof window !== "undefined" && window.isSecureContext === false) {
    return Promise.reject(new PositionError("INSECURE"));
  }
  return new Promise((resolve, reject) => {
    navigator.geolocation.getCurrentPosition(
      ({ coords }) =>
        resolve({
          latitude: coords.latitude.toFixed(6),
          longitude: coords.longitude.toFixed(6),
          accuracyMeters: Math.min(coords.accuracy, 100_000).toFixed(1),
        }),
      (error) =>
        reject(
          new PositionError(
            error.code === error.PERMISSION_DENIED
              ? "DENIED"
              : error.code === error.TIMEOUT
                ? "TIMEOUT"
                : "UNAVAILABLE",
          ),
        ),
      { enableHighAccuracy: true, timeout: TIMEOUT_MS, maximumAge: 0 },
    );
  });
}

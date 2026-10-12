/** Every IANA timezone the browser knows, with `current` kept (first) even when the browser does not list it. */
export function timezoneOptions(current?: string): string[] {
  const all = typeof Intl.supportedValuesOf === "function" ? Intl.supportedValuesOf("timeZone") : [];
  if (!current || all.includes(current)) return all.length ? all : current ? [current] : [];
  return [current, ...all];
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Whether a URL segment has the shape of an entity id. Not whether the record exists — the backend decides that. */
export function isUuid(value: string): boolean {
  return UUID.test(value);
}

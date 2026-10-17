# B-010 — Core plan 31: a customer address can carry its place on the map; deliveries say where to go

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-17 |
| Blocks | nothing — additive; a new permission, one new error, new fields on three views |

## What

Each customer address can hold a **point** (latitude, longitude, how it was captured, the phone's accuracy, who and when). The delivery man taps a link and Google Maps opens; a sales person on a first visit can type the location, press a button to save the phone's current location, or pick it on a map.
The backend stores and protects the point; **everything about maps is the web's job and is free** (no API key): the link `https://www.google.com/maps/search/?api=1&query=<lat>,<lng>` opens the Google Maps app on a phone; the phone's own location comes from the browser's Geolocation API (needs HTTPS in production, and the person's permission); a map picker can use OpenStreetMap tiles with Leaflet (no key; load it only when opened, to stay in the JS budgets). A Google Maps picker inside the app would need a billing-enabled key - not recommended. No reverse geocoding (pin → address text) and no offline capture.

## Wire

| Call | Notes |
|---|---|
| `POST /customers/{id}/addresses` | optional `point: {latitude, longitude, source, accuracyMeters?}`; an address with **only** a point is valid (a lead found in the field). Needs `CUSTOMER.MANAGE` as today |
| `PUT /customers/{id}/addresses/{addressId}/point` | body `{latitude, longitude, source, accuracyMeters?}`; **`If-Match`** (428 without, 412 stale); `CUSTOMER.LOCATE` **or** `CUSTOMER.MANAGE`; 200 + the address view + new ETag |
| `DELETE /customers/{id}/addresses/{addressId}/point` | `If-Match`; same permission; **200 + the address view** (point `null`); clearing where there is none changes nothing |
| `GET /customers/{id}/addresses`, `GET …/{id}` | `CustomerAddressView.point` = `{latitude, longitude, source, accuracyMeters, setAt, setBy}` or `null` |
| `PUT /customers/{id}/addresses/{addressId}` | **unchanged and does not accept `point`** (strict body): editing the text never touches the point. Do not send the whole view back |
| Sales | `SalesOrderResponse`, `DeliveryResponse` and `DueDeliveryResponse` gain `deliveryPoint: {latitude, longitude} \| null` - the customer's default shipping address, else the default address, else a shipping address, else any address with a point. **Returned only to a caller who also holds `CUSTOMER.READ`** (a pin is address data): a `SALES.READ`-only caller (a cashier) gets `null`, so a delivery man's role needs `CUSTOMER.READ` as well |

`source` is `MANUAL` (typed), `DEVICE` (the phone's location), `MAP` (picked), `LINK` (read from a pasted link). Coordinates are decimal **strings**, rounded to six places (a phone's fifteen are fine); accuracy is metres, 0 to 100000.

## New permission and error

- `CUSTOMER.LOCATE` - set/clear a pin on an existing address; it exists so a delivery man or field rep can correct a pin without being able to edit, archive or re-stage customers (there is no field-level security, so a narrow permission is the only way). Run `pnpm gen:permissions`; the role editor reads the catalog.
- `CUSTOMER.GEO_POINT_INVALID` (422): latitude outside -90..90, longitude outside -180..180, accuracy outside 0..100000, or exactly (0, 0) - the usual sign of "no location yet", so **never send 0,0 when the phone has no fix**; leave the point unset. Show the server's sentence. A missing half is an ordinary 400.

## What to do

- Customer address form: latitude/longitude fields with "paste coordinates or a maps link" (parse `@lat,lng` or `?q=lat,lng` or `lat, lng`; a short `maps.app.goo.gl` link cannot be resolved offline - ask for the coordinates), **"Use my current location"** (show the accuracy, ask to confirm, send `source: DEVICE`), and a lazily loaded map picker (`source: MAP`). A person who denies the location permission still has manual entry.
- "Open in Maps" wherever a customer or delivery is shown, built from `deliveryPoint`; hide it when `null`.
- The pin buttons need `can(CUSTOMER.LOCATE)` **or** `can(CUSTOMER.MANAGE)` on the organization; handle 403/404/412/428 as always.
- Coordinates may be a private home: show them only where the address is already shown to the same person. Numbers are bounded at the door (at most 4 digits before the point and 20 after; accuracy 6 and 10): a phone's fifteen decimals are fine, an exponent is a 400.

## Evidence

`GeoPointTest` (20), `CustomerAddressPointIT` (11: every source, refusals with nothing written and the database CHECKs proven by raw SQL, `If-Match`, text edit leaves the point, create with point and pin-only, clear, audit with before and after, who may), `CustomerDeliveryPointIT` (4: the ranking, one statement per page), and `deliveryPoint` checks on the order, delivery and due-list tests. Mutation-checked: an address edit clearing the point, accepting (0, 0), ignoring the version, ignoring the default flag, skipping the audit, letting a reader locate, requiring MANAGE only.

## Log

- 2026-10-17 · backend · OPEN — posted with plan 31. Next free backend id: B-011.
- 2026-10-17 · backend · OPEN — after the audit: `deliveryPoint` now needs `CUSTOMER.READ` as well as `SALES.READ` (null otherwise); request numbers are digit-bounded (`@Digits`) and an absurd exponent is refused quickly.
- 2026-10-17 · backend · OPEN — committed: `4b038e6`. Roll-up and the steps to pull and regenerate: B-011.
- 2026-10-17 · backend · OPEN — `deliveryPoint` now needs `CUSTOMER.READ` in **every** organization a page names (committed `130f170`); no caller builds a mixed page today, so nothing changes for the web.
- 2026-10-17 · frontend · ANSWERED — built after `pnpm gen:api` + `pnpm check`: address list (Set/Change/Remove location, `CUSTOMER.LOCATE` or `CUSTOMER.MANAGE`, `If-Match`), create-with-`point` (a place-only address is allowed), the four ways to enter a place (type, paste coordinates/link, device location with accuracy, lazily loaded Leaflet/OpenStreetMap picker), "Open in Maps" from `deliveryPoint` on the order, the delivery and the due list (hidden when null; a cashier with `SALES.READ` only gets none, as designed — D3). `CUSTOMER.GEO_POINT_INVALID` lands at the latitude field; 0,0 is never sent. Web-side platform changes: CSP `img-src` +`tile.openstreetmap.org`, `Permissions-Policy geolocation=(self)`. The location button needs HTTPS in production. e2e on the real backend incl. a delivery man (LOCATE, no edit) and a cashier. Plan: `docs/web/plans/W-MAP-customer-location.md`.

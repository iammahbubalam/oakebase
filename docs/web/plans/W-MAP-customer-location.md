# W-MAP — A customer's place on the map (B-010)

Status: **BUILT 2026-10-17** to the design approved with the V1 release plan (§4, "go"; Leaflet approved, D2).

**What a person can do.**
- On a customer's address list: *Set location* / *Change location* (needs `CUSTOMER.LOCATE`, or `CUSTOMER.MANAGE`), *Remove location* (asks first). It is its own command (`PUT`/`DELETE …/point`, `If-Match`), never part of editing the address text, so a delivery man who may only locate cannot edit or delete the address.
- On a new address: an optional "Location on the map" (an address with only a place is valid: a customer found in the field), sent as `point` on create.
- Four ways to enter a place, one `PointDraft` (`lib/geo/point-draft.ts`): type latitude/longitude; paste coordinates or a Google Maps link (`lib/geo/parse-point.ts`; short `maps.app.goo.gl` links are refused with what to do instead); **Use my current location** (`lib/geo/current-position.ts`, browser Geolocation, shows the accuracy, asks the person to check it, source `DEVICE`); **Pick on a map** (Leaflet + OpenStreetMap, `map-point-picker.client.tsx`, source `MAP`). A refused or missing fix leaves the place empty, never 0, 0.
- **Open in Maps** (`components/patterns/open-in-maps.tsx`, keyless `google.com/maps/search/?api=1&query=`) on the address list, the order, the delivery and the due-deliveries list, from `deliveryPoint`; nothing is shown when it is null (people who may not read customers get null from the server).

**Rules kept.** Coordinates are decimal strings, six decimals, never `Number` in a request; 0, 0 is judged after rounding and never sent; the server's `CUSTOMER.GEO_POINT_INVALID` lands at the latitude field in the catalog's words; 412/428/403/404 as everywhere.

**Platform changes this needed (each tested).**
- CSP `img-src` allows `https://tile.openstreetmap.org` (images only; the only outside origin).
- `Permissions-Policy: geolocation=(self)` (was off); camera, microphone, payment, usb stay off. Production needs HTTPS for the location button (`localhost` works).
- Leaflet 1.9.4 is a lazy chunk: `dynamic(..., { ssr: false })`, loaded only when "Pick on a map" is opened (the customer page stays inside its budget, 279/280 KiB).
- `AddressFields` is generic over the caller's form (a customer's new address carries the place too).

**Tests.** Unit: parser table (coordinates, every Google link form, short link, range, 0,0 after rounding), point draft, current-position (granted, denied, timeout, unsupported, insecure), policy (LOCATE vs MANAGE), CSP, headers; component: PointInput (typing, pasting, device, denied, map click, remove), locate dialog (If-Match, source, nothing sent for empty/0,0, server refusal at the field, remove asks first), list controls by permission, create-with-point and create-without. e2e (`customer-location.spec.ts`, real backend and a real browser incl. granted geolocation and a real Leaflet map click): paste → saved → Open in Maps on the order; impossible place; device location; map click; remove; new address with only a place; a delivery man (LOCATE, no edit) and a cashier (no map on the order).

**Not done, by decision.** Reverse geocoding (pin → address text) and offline capture (project decisions); a Google-Maps picker (needs a billing key).

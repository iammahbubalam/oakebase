# Plan 31 — a customer's place on the map: saved once, opened in Google Maps by the delivery man, captured in the field by sales

Status: **approved by the owner 2026-10-17 ("go with 29b then 31 then 30", the plan's defaults) and built 2026-10-17 - see PROGRESS for the build notes.**

> **Refinements made while building (nothing else differs):** (1) setting or clearing a point is allowed to a holder of `CUSTOMER.LOCATE` **or** `CUSTOMER.MANAGE` - the plan said MANAGE did not imply LOCATE, which would have stopped a customer manager pinning their own customers; it is a rule of this one operation, not a general implication system. (2) `DELETE .../point` answers **200 with the address view and the new ETag** (not 204), so the web can refresh its copy without a second call; clearing where there is no point changes nothing, not even the version. (3) The range and (0, 0) refusals are **422 `CUSTOMER.GEO_POINT_INVALID`** from the domain however the value arrives; only a missing half (`latitude` without `longitude`) is a 400 validation failure at the boundary. (4) `PUT /customers/{id}/addresses/{id}` does not accept a `point` property (request bodies are strict) - the point has its own command. (5) `deliveryPoint` is resolved opt-in per response (`SalesLabels.Request.deliveryPoints()`), so only the order, delivery and due views pay the one extra query. (6) The demo company's customers carry pins (`scripts/demo/load_demo.py`). (7) **After the audit:** `deliveryPoint` is returned only to a caller who also holds `CUSTOMER.READ` on the organization (null otherwise), which is what section 6 always said - the first build exposed it to any `SALES.READ` holder; a pin is address data and the address is `CUSTOMER.READ`'s. (8) The request bounds the digits of the numbers (`@Digits`), and `GeoPoint` rejects an absurd magnitude by comparison before rescaling: `BigDecimal.setScale` on `1e99999999` measured about 37 s of CPU. (9) `CUSTOMER.LOCATE` is used together with `CUSTOMER.READ`: a customer you cannot see cannot be located (the 404 comes first). (10) **Names as built:** the published query is `CustomerQuery.deliveryPointsOf` (not `deliveryPoints`); the planned test files `CustomerQueryDeliveryPointIT`, `SalesDeliveryPointIT` and `CustomerPointAuthorizationIT` became `CustomerDeliveryPointIT`, `DeliveryPointVisibilityIT` (plus checks in `DeliveryApiIT` and `RecurringOrderTemplateApiIT`) and `CustomerAddressPointIT.authorization` / `locateIsNarrow`; the CHECK constraints in `V8` are named `customer_address_latitude_range` and `..._longitude_range` (behaviour identical to section 3). (11) **After an automated security review of the commit:** `SalesLabels.Request.deliveryPoints(organizationId)` kept one organization, so a page that ever mixed organizations would have been decided by the last one named. It now collects every organization named and returns points only if the caller holds `CUSTOMER.READ` in **all** of them (otherwise none for the page). Every caller builds a one-organization page today, so this was defence in depth, not an open hole; `SalesLabelsDeliveryPointTest` (dynamic-proxy fakes, no mocking library in the project) holds it, mutation-checked. (12) **Accepted gap:** "one customer query per page" is asserted at the query level (`CustomerDeliveryPointIT`), not through the sales views - by construction it is one call in `SalesLabels.Request.resolve`.
Origin: the owner's request of 2026-10-17 - save each customer's location coordinates for free; the delivery man taps it and Google Maps opens; a sales/marketing person who just found a new customer
can type the location, press a button to save the device's current location, or pick it on a map.

**Goal:** every customer address can carry a verified map point (latitude, longitude, how it was captured, how accurate, when, by whom); it can be set, corrected and cleared by the people in the field
without being able to edit anything else about the customer; and the delivery documents carry the customer's point so the web can open it in a maps app with one tap.

**In scope:** the point on `customer_address`; set/clear commands; a narrow permission; the point on the customer views and on the sales order / delivery / due-delivery views; audit with before and after; tests; notes for the web (B-010).
**Out of scope:** §9. **Schema:** columns added to `customer.customer_address` by **editing `V8__customer.sql` in place** (pre-launch rule; no new migration). **New permission:** `CUSTOMER.LOCATE`.

## 1. Can it be done, and what is free

| Need | Answer | Cost |
|---|---|---|
| Store coordinates | yes - plain numbers in our own database | free |
| Delivery man taps → Google Maps opens | yes - a link `https://www.google.com/maps/search/?api=1&query=<lat>,<lng>` opens the Google Maps app on a phone (or the website); **no API key, no billing, nothing sent from our server to Google** | free |
| Sales person: "save my current location" button | yes - the browser's built-in Geolocation API (a few lines in the web app); needs the site on HTTPS and the person's permission; reports an accuracy radius, which we store | free |
| Type the location by hand | yes - latitude/longitude fields, or paste `23.7806, 90.4150`, or paste a Google Maps link that contains the coordinates | free |
| Pick on a map | yes - OpenStreetMap tiles with the Leaflet library: no key; fine for a few field users (OSM's tile policy forbids heavy use; at scale use a tile provider's free tier or host tiles) | free at this size |
| Pick on a **Google** map inside our app | needs a Google Maps JavaScript API key with billing enabled (free monthly credit, then paid) | **not free - not recommended** |
| Fill the address text from the pin (reverse geocoding) | no free, reliable, policy-safe service for production use | **not included** |
| Work with no signal while hunting | no - the system has no offline mode (project decision Q-2) | not included |

The backend's whole job is therefore small and safe: store a validated point, say how it was captured, control who may change it, and put it where the delivery screens can reach it. Everything about maps is the web's job and costs nothing.

## 2. The design in one paragraph

A **customer address** gets an optional **point**: `latitude`, `longitude` (exact decimals, never floating point), a `source` (`MANUAL` typed, `DEVICE` taken from the phone's GPS, `MAP` picked on a map, `LINK` parsed from a pasted maps link), an optional `accuracyMeters` (what the phone reported), and who/when it was set
(server time and the caller - "when the system was told", rule 9's `created_at` sense). The point belongs to the **address**, not the customer, because a customer can have several places (a shop and a godown) and the delivery goes to the shipping one. A new lead found in the field is simply a customer
with one address whose lines are empty and whose point is set - all address lines are already optional. The point is changed only through its own commands, so editing an address's text can never erase it by accident.

## 3. Schema (edited in place in `V8__customer.sql`)

```sql
ALTER-IN-PLACE of CREATE TABLE customer.customer_address:
    latitude             numeric(9,6),
    longitude            numeric(9,6),
    point_source         varchar(10),
    point_accuracy_m     numeric(8,1),
    point_set_at         timestamptz,
    point_set_by         uuid,

    CONSTRAINT customer_address_point_range
        CHECK (latitude  IS NULL OR latitude  BETWEEN -90  AND 90),
    CONSTRAINT customer_address_point_range_lng
        CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    CONSTRAINT customer_address_point_whole
        CHECK ((latitude IS NULL) = (longitude IS NULL)
           AND (latitude IS NULL) = (point_source IS NULL)
           AND (latitude IS NULL) = (point_set_at IS NULL)),
    CONSTRAINT customer_address_point_source_valid
        CHECK (point_source IS NULL OR point_source IN ('MANUAL', 'DEVICE', 'MAP', 'LINK')),
    CONSTRAINT customer_address_point_not_null_island
        CHECK (latitude IS NULL OR NOT (latitude = 0 AND longitude = 0)),
    CONSTRAINT customer_address_point_accuracy
        CHECK (point_accuracy_m IS NULL OR point_accuracy_m BETWEEN 0 AND 100000)
```

`numeric(9,6)` is about 0.1 m, more than any phone delivers. The database refuses half a point, an out-of-range point and the classic "0,0" mistake, whatever code writes the row. No new index (nothing searches by coordinate in V1).

## 4. Aggregate and invariants

`CustomerAddress` (rich aggregate, rule 17) gains `placePoint(GeoPoint, source, accuracy, setBy, at)` and `clearPoint()`; `GeoPoint` is a small value record in the customer module validating range and refusing (0, 0). Rules:

1. Latitude and longitude arrive together or not at all.
2. Setting a point replaces the previous one; clearing leaves none. Both move the address `@Version`.
3. The text of the address and the point change through different commands; `PUT /customers/{id}/addresses/{addressId}` does **not** touch the point.
4. The point is optional everywhere; no document requires one.

## 5. API surface and error codes

| Call | Notes |
|---|---|
| `POST /customers/{id}/addresses` | request gains optional `point: {latitude, longitude, source, accuracyMeters?}`; needs `CUSTOMER.MANAGE` as today; an address with **only** a point is valid |
| `PUT /customers/{id}/addresses/{addressId}/point` | body as above; `If-Match` (428 without, 412 stale); needs `CUSTOMER.LOCATE`; 200 + new ETag |
| `DELETE /customers/{id}/addresses/{addressId}/point` | `If-Match`; `CUSTOMER.LOCATE`; 204 |
| `GET /customers/{id}`, `/addresses` | `CustomerAddressView` gains `point` (null when none): `{latitude, longitude, source, accuracyMeters, setAt, setBy}` |
| Sales views | `SalesOrderResponse`, `DeliveryResponse`, `DueDeliveryResponse` gain `deliveryPoint: {latitude, longitude} \| null` = the customer's point of its **default SHIPPING** address, else its default address, else the only/first address that has one; resolved with **one batch call** `CustomerQuery.deliveryPoints(Collection<customerId>)` |

Rules on the wire: coordinates are decimal **strings**; a built maps link is the web's concern (presentation), not an API field.
New codes: `CUSTOMER.GEO_POINT_INVALID` (422: out of range, the (0,0) mistake, or latitude without longitude), `CUSTOMER.ADDRESS_NOT_FOUND` (404; exists - reused for an address outside the caller's organization, same code as an unknown id, rule 16).

**Permission `CUSTOMER.LOCATE`** (organization-scoped like all customer permissions): "Set or clear the map location of an existing customer address." It exists so a delivery man or a field rep can correct a pin without being able to edit, archive or re-stage customers
(there is no field-level security, §3.12 of the shared guide, so a narrow permission is the only way). `CUSTOMER.MANAGE` also covers it by being listed in the same roles - the system has no permission implication, and this plan does not add one.
Creating an address (even pin-only) still needs `MANAGE`; a field rep who creates leads has it already.

## 6. Audit and privacy

- Every set and clear writes an audit entry `CUSTOMER.ADDRESS_POINT_SET` / `_CLEARED` with the customer and address ids and **before/after** (so a wrongly moved pin can be traced to a person and put back).
- A customer's coordinates can be a private person's home. The backend never sends them to a third party; opening a maps app happens on the user's own device. They are exposed only to holders of `CUSTOMER.READ` (as the address already is). Say so in the web's setup help.
- Accuracy is stored so a 3 km phone fix is never mistaken for a door; the web shows it and may warn.

## 7. Files (by path)

New: `customer/internal/domain/GeoPoint.java`, `customer/api/type/GeoPointSource.java`, `customer/api/view/GeoPointView.java`, `customer/internal/web/request/{SetAddressPointRequest}.java`, `customer/internal/permission` entry `CUSTOMER.LOCATE`, `CustomerError` entries.
Changed: `src/main/resources/db/migration/V8__customer.sql` (in place); `CustomerAddress.java`; `CustomerAddressService.java` (set/clear, audit, If-Match, permission); `CustomerAddressController.java`; `CreateCustomerAddressRequest.java`; `CustomerAddressView.java` + mapper; `CustomerQuery.java` / `CustomerService.java` (+ `deliveryPoints`);
`sales/internal/service/*` mappers and `SalesOrderResponse`, `DeliveryResponse`, `DueDeliveryResponse`; `scripts/demo/load_demo.py` (give the demo customers real Dhaka/Chattogram points, so the hand check has data); `TestIdentities` if a helper is needed; docs (guide §6.2, permission and error catalogs regenerated, PROGRESS, thread **B-010**).
Tests: `GeoPointTest` (value rules), `CustomerAddressPointIT` (raw-SQL seeded), `CustomerQueryDeliveryPointIT` (raw-SQL, the new api method), `SalesDeliveryPointIT` (views carry the point, one customer query for the page), `CustomerPointAuthorizationIT`.

## 8. Tests (and the ten)

- Set with each `source`; replace; clear; the row's `point_set_by/at` come from the caller and the server clock.
- Refusals with nothing written: latitude 91, longitude −181, (0, 0), latitude without longitude, accuracy −1 - at the API (422) **and** the database CHECKs proven by raw SQL inserts.
- `If-Match`: 428 without, 412 stale, success moves the version; `PUT` of the address text leaves the point intact; create-with-point stores it.
- Authorization (test 6 family): `CUSTOMER.LOCATE` holder can set/clear on an existing address but cannot create an address, edit text, archive or re-stage; `CUSTOMER.READ` only → 403; another organization's address → 404 identical to unknown; the denial is audited.
- Audit entries carry before and after.
- Sales: `deliveryPoint` picks the default SHIPPING address, falls back correctly, is `null` when none; due list / order / delivery pages cost one customer query regardless of size.
- Mutation checks, each red then restored: let the address `PUT` clear the point; drop the (0,0) check; drop the `If-Match` requirement; resolve the delivery point from a non-default address; skip the audit entry.
- Touches test 6; none of the others.

## 9. Deliberately NOT in this plan

Reverse geocoding (pin → address text); geofencing, "you are at the customer" checks or live tracking of staff; route planning and multi-stop links (a later, web-only extension: a maps directions link with waypoints); duplicate warnings for two customers on one pin; storing a photo of the shopfront; an offline capture mode;
coordinates on suppliers or locations (`organization.location` has its own address fields; the same pattern can be copied the day it is wanted); any Google API call from the backend; map tiles or keys in the backend.

## 10. What the web does (for thread B-010 - the web's work, estimated here so the owner sees the whole feature)

- Customer address form: latitude/longitude fields, "paste coordinates or a maps link", **"Use my current location"** (browser Geolocation; shows the accuracy; asks to confirm; stores `source: DEVICE`), and a map picker (Leaflet + OpenStreetMap, loaded only when opened, to stay inside the JS budgets; `source: MAP`).
- A **"Open in Maps"** button wherever a customer or delivery is shown, built from `deliveryPoint`: `https://www.google.com/maps/search/?api=1&query=<lat>,<lng>`; on a phone it opens the Google Maps app.
- Needs HTTPS in production for the location button (localhost works in development); a person who denies the permission still has manual entry.

## 11. How the owner verifies by hand

1. Rebuild the dev DB, `make demo` (demo customers now have points).
2. `GET /customers/{id}/addresses` shows a `point`; open the web's customer page (after the web slice) or paste `https://www.google.com/maps/search/?api=1&query=<lat>,<lng>` in a browser: the right place opens.
3. `PUT /customers/{id}/addresses/{a}/point` with `{"latitude":"23.7806","longitude":"90.4150","source":"DEVICE","accuracyMeters":"12.5"}` and the ETag → 200; again with a stale ETag → 412; with `{"latitude":"0","longitude":"0",…}` → 422 `CUSTOMER.GEO_POINT_INVALID`.
4. Edit the address text with `PUT …/addresses/{a}` → the point is still there.
5. Sign in as a user with only `CUSTOMER.LOCATE` + `CUSTOMER.READ`: setting a point works, creating an address or editing the name is 403.
6. `GET /deliveries` and `/recurring-order-templates/due` carry `deliveryPoint`.
7. `GET /audit-log` (super admin) shows `CUSTOMER.ADDRESS_POINT_SET` with before and after.

## 12. Verification gates

`./mvnw clean verify -Ddocs.write=true` green (permission and error catalogs regenerate); one sonnet `module-auditor` scoped to `customer` address/point and the sales read mapping; commit proposed, not made.

## 13. Decisions for the owner (each has a default - "go" accepts all)

1. **The point lives on the address, not the customer** (a customer may have several places). *Default: address.*
2. **New narrow permission `CUSTOMER.LOCATE`** for setting/clearing a pin on an existing address. *Default: yes.* (Alternative: reuse `CUSTOMER.MANAGE` - simpler, but a delivery man could then edit and archive customers.)
3. **The address text `PUT` never touches the point.** *Default: yes.*
4. **Web map picker uses OpenStreetMap/Leaflet, not Google Maps** (free, no key). *Default: yes.* The "Open in Maps" link still opens **Google Maps** on the user's phone.
5. **`deliveryPoint` on order / delivery / due views** (so the delivery man's screen needs no extra call). *Default: yes.*

import { expect, test } from "./support/test";
import { access, locationTarget, type Session, type Structure } from "../src/domain/access";
import { Permission, type PermissionCode } from "../src/generated/permissions";
import { Backend } from "./support/backend";
import { buildCompany, type Company, type PlaceKey } from "./support/personas";

/**
 * The browser's rule and the server's rule must be the same rule. For every person of the demo company and a fixed list of
 * (permission, place) pairs, `access()` — the function that decides what a screen offers — is evaluated on that person's real
 * `/me` and the real structure, and compared with what the API really does for an equivalent call:
 *
 *   `no`  ⇔ the API refused (403 or 404)        `yes` ⇔ the API did not refuse (a 409 means "allowed, but the place cannot do it")
 *
 * `unknown` must never happen here — the structure is complete — so it fails too. A disagreement names the person, the permission and
 * the place: either the screen would offer something the server refuses, or hide something it allows.
 */
test.describe.configure({ mode: "serial" });

let admin: Backend;
let co: Company;
let structure: Structure;
const countIds: Partial<Record<PlaceKey, string>> = {};

test.beforeAll(async () => {
  admin = await Backend.signedIn();
  co = await buildCompany(admin);
  const [locations, units] = await Promise.all([
    admin.listLocations(co.organizationId),
    admin.listOrgUnits(co.organizationId),
  ]);
  structure = {
    organizationId: co.organizationId,
    locations: new Map(
      locations.map((l) => [
        l.id,
        { parentLocationId: l.parentLocationId, effectiveOrgUnitId: l.effectiveOrgUnitId },
      ]),
    ),
    orgUnits: new Map(units.map((u) => [u.id, { parentOrgUnitId: u.parentOrgUnitId }])),
  };
  // A stock count at every place gives each place a document readable under INVENTORY.READ there.
  for (const key of Object.keys(co.places) as PlaceKey[]) {
    const count = await admin.create<{ id: string }>("/api/v1/stock-counts", {
      locationId: co.places[key].id,
      prefill: "NONE",
    });
    countIds[key] = count.id;
  }
});

test.afterAll(async () => {
  await admin?.dispose();
});

type Probe = {
  permission: PermissionCode;
  /** The cheapest real call that needs `permission` at `place`; its status. */
  call: (client: Backend, place: PlaceKey) => Promise<number>;
  places: PlaceKey[];
};

const ALL: PlaceKey[] = ["whs", "gul", "gulRoom", "ctg", "central", "dc"];
const refused = (status: number) => status === 403 || status === 404;

const probes: Probe[] = [
  {
    permission: Permission.SALES_READ,
    places: ["whs", "gul", "ctg", "dc"],
    call: (c, place) => c.status(`/api/v1/sales-orders/${co.orders[place]}`),
  },
  {
    permission: Permission.INVENTORY_READ,
    places: ALL,
    call: (c, place) => c.status(`/api/v1/stock-counts/${countIds[place]}`),
  },
  {
    permission: Permission.SALES_SELL,
    places: ALL,
    call: async (c, place) =>
      (
        await c.tryPost("/api/v1/sales-orders", {
          organizationId: co.organizationId,
          locationId: co.places[place].id,
          customerId: co.customer.id,
          occurredAt: new Date().toISOString(),
          lines: [
            {
              productId: co.product.id,
              uomId: co.product.uomId,
              quantity: "1.000000",
              unitPrice: "150.0000",
            },
          ],
        })
      ).status,
  },
  {
    permission: Permission.INVENTORY_ADJUST,
    places: ALL,
    call: async (c, place) =>
      (
        await c.tryPost("/api/v1/inventory/adjustments", {
          locationId: co.places[place].id,
          productId: co.product.id,
          quantity: "1.000000",
          unitCost: "40.0000",
          reasonCode: "OPENING_BALANCE",
          occurredAt: new Date(Date.now() - 3_600_000).toISOString(),
        })
      ).status,
  },
  {
    permission: Permission.INVENTORY_TRANSFER_REQUEST,
    places: ["whs", "gul", "gulRoom", "ctg", "dc"],
    call: async (c, place) =>
      (
        await c.tryPost("/api/v1/stock-transfers", {
          mode: "REQUEST",
          fromLocationId: co.places.central.id,
          toLocationId: co.places[place].id,
          occurredAt: new Date().toISOString(),
          lines: [{ productId: co.product.id, quantity: "1.000000" }],
        })
      ).status,
  },
];

const PEOPLE = ["manager", "shop", "counter", "store", "region", "dc", "accounts"] as const;

for (const person of ["admin", ...PEOPLE] as const) {
  test(`${person}: what a screen offers is what the server allows, for every probed (permission, place)`, async () => {
    const client =
      person === "admin"
        ? admin
        : await Backend.asUser(co.personas[person].username, co.personas[person].password);
    try {
      const me = await client.me();
      const session: Session = {
        userId: me.userId,
        displayName: person,
        superAdmin: me.superAdmin,
        organization: null,
        grants: me.grants.map((g) => ({
          permission: g.permission,
          scopeType: g.scopeType as "ORGANIZATION" | "ORG_UNIT" | "LOCATION",
          scopeId: g.scopeId,
        })),
        structure,
      };
      const disagreements: string[] = [];
      let checked = 0;
      for (const probe of probes) {
        for (const place of probe.places) {
          const expected = access(
            session,
            probe.permission,
            locationTarget(co.organizationId, co.places[place].id),
          );
          const status = await probe.call(client, place);
          checked += 1;
          if (expected === "unknown")
            disagreements.push(
              `${person} · ${probe.permission} @ ${place}: the screen could not tell ("unknown") although the structure is complete`,
            );
          else if (expected === "no" && !refused(status))
            disagreements.push(
              `${person} · ${probe.permission} @ ${place}: the screen hides it but the server allowed it (${status})`,
            );
          else if (expected === "yes" && refused(status))
            disagreements.push(
              `${person} · ${probe.permission} @ ${place}: the screen offers it but the server refused (${status})`,
            );
        }
      }
      expect(checked).toBeGreaterThan(20);
      expect(disagreements).toEqual([]);
    } finally {
      if (client !== admin) await client.dispose();
    }
  });
}

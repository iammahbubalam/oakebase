#!/usr/bin/env python3
"""
Load a believable demo company into a running Oakebase, through the real HTTP API (core plan 18,
section D) — so every business rule, posting and permission check runs exactly as it would for a
real user. Nothing here touches the database directly.

    make run                                      # in one terminal, against a local database
    DEMO_ADMIN_PASSWORD=... make demo             # in another

Safe to run again: every create sends a deterministic Idempotency-Key and every timestamp is
anchored to a base date saved on the first run, so a second run sends identical requests and the
server replays them instead of creating duplicates. The demo users' passwords are generated on the
first run and kept, with that base date, in scripts/demo/.demo-state.json (git-ignored).

Refuses to run against anything but localhost unless DEMO_ALLOW_REMOTE=yes — never point this at a
production system.

Environment:
    OAKEBASE_URL          default http://localhost:8080
    DEMO_ADMIN_USERNAME   default admin (the bootstrap super admin)
    DEMO_ADMIN_PASSWORD   required
    DEMO_ALLOW_REMOTE     set to "yes" to allow a non-localhost OAKEBASE_URL
"""

import json
import os
import secrets
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path
from zoneinfo import ZoneInfo

API = os.environ.get("OAKEBASE_URL", "http://localhost:8080").rstrip("/")
STATE_FILE = Path(__file__).with_name(".demo-state.json")
KEY_PREFIX = "demo-v2"
DHAKA = ZoneInfo("Asia/Dhaka")


# ---------------------------------------------------------------- plumbing

class ApiError(Exception):
    def __init__(self, status, body):
        super().__init__(f"{status}: {body}")
        self.status = status
        self.body = body

    @property
    def code(self):
        return self.body.get("code") if isinstance(self.body, dict) else None


class Client:
    def __init__(self, token=None):
        self.token = token

    def call(self, method, path, body=None, key=None, if_match=None):
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request(API + path, data=data, method=method)
        request.add_header("Accept", "application/json")
        if data is not None:
            request.add_header("Content-Type", "application/json")
        if self.token:
            request.add_header("Authorization", "Bearer " + self.token)
        if key:
            request.add_header("Idempotency-Key", f"{KEY_PREFIX}:{key}")
        if if_match is not None:
            request.add_header("If-Match", f'"{if_match}"')
        # Sessions are bound to a device; the loader is one, always the same.
        request.add_header("X-Device-Id", "oakebase-demo-loader")
        try:
            with urllib.request.urlopen(request) as response:
                text = response.read().decode()
                return json.loads(text) if text else None
        except urllib.error.HTTPError as e:
            text = e.read().decode()
            try:
                parsed = json.loads(text)
            except ValueError:
                parsed = text
            raise ApiError(e.code, parsed) from None
        except urllib.error.URLError as e:
            # Nothing answered: the backend is not running (or not yet up). Say so instead of a stack trace.
            fail(f"cannot reach {API} ({e.reason}).\n"
                 "  Start the backend first, in another terminal:  make run\n"
                 "  and wait for the line that says the application has started, then run `make demo` again.")

    def get(self, path, **params):
        query = "?" + urllib.parse.urlencode(params) if params else ""
        return self.call("GET", path + query)

    def post(self, path, body=None, key=None):
        return self.call("POST", path, body, key)

    def put(self, path, body, if_match=None):
        return self.call("PUT", path, body, if_match=if_match)


def step(message):
    print(f"  · {message}", flush=True)


def fail(message):
    print(f"\n✗ {message}", file=sys.stderr)
    sys.exit(1)


# ---------------------------------------------------------------- state

def load_state():
    if STATE_FILE.exists():
        return json.loads(STATE_FILE.read_text())
    return {}


def save_state(state):
    STATE_FILE.write_text(json.dumps(state, indent=2) + "\n")
    STATE_FILE.chmod(0o600)


def base_time(state):
    """
    Nine days ago at 09:00 Dhaka time, clamped into the current fiscal year (July start — the
    company's default): a fresh company has only the year containing today, so nothing may be dated
    before its first day. Saved on the first run, so a rerun sends identical timestamps.
    """
    if "base" not in state:
        today = datetime.now(DHAKA).date()
        fy_start = today.replace(month=7, day=1) if today.month >= 7 else today.replace(year=today.year - 1, month=7, day=1)
        base_day = max(today - timedelta(days=9), fy_start)
        state["base"] = datetime(base_day.year, base_day.month, base_day.day, 9, 0, tzinfo=DHAKA).isoformat()
    return datetime.fromisoformat(state["base"])


class Timeline:
    """
    Business timestamps between the base and the first run, in order — never in the future. The
    spacing is fixed on the first run and saved with the base: recomputed from "now" on a rerun, every
    timestamp would move, and a reused Idempotency-Key with a different body is (rightly) refused.
    """

    def __init__(self, base, state):
        self.base = base
        if "stepSeconds" not in state:
            now = datetime.now(DHAKA)
            state["stepSeconds"] = int(min(timedelta(hours=20), (now - base) / 12).total_seconds())
        self.step = timedelta(seconds=state["stepSeconds"])

    def at(self, slot):
        moment = self.base + self.step * slot
        return moment.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")

    def day(self, slot):
        return (self.base + self.step * slot).date().isoformat()


# ---------------------------------------------------------------- the company

UNITS = [("PCS", "Piece"), ("KG", "Kilogram"), ("L", "Litre"), ("CRATE", "Crate")]
CATEGORIES = [("DAIRY", "Dairy"), ("GROCERY", "Grocery"), ("HOUSEHOLD", "Household"), ("BEVERAGE", "Beverage")]

# code, name, category, base unit, batch-tracked (shelf life days), catalog price, unit cost
PRODUCTS = [
    ("MILK-1L", "Fresh Milk 1 Litre", "DAIRY", "L", 7, "95", "72"),
    ("MILK-500", "Fresh Milk 500 ml", "DAIRY", "PCS", 7, "50", "38"),
    ("YOG-500", "Sweet Yogurt 500 g", "DAIRY", "PCS", 10, "120", "85"),
    ("GHEE-400", "Pure Ghee 400 g", "DAIRY", "PCS", 180, "650", "520"),
    ("BUT-200", "Butter 200 g", "DAIRY", "PCS", 60, "280", "215"),
    ("CHS-250", "Cheddar Cheese 250 g", "DAIRY", "PCS", 90, "420", "330"),
    ("RICE-5", "Miniket Rice 5 kg", "GROCERY", "PCS", None, "420", "360"),
    ("ATTA-2", "Atta 2 kg", "GROCERY", "PCS", None, "130", "108"),
    ("SUGAR", "Sugar", "GROCERY", "KG", None, "135", "118"),
    ("LENTIL", "Red Lentil", "GROCERY", "KG", None, "125", "104"),
    ("OIL-5", "Soybean Oil 5 L", "GROCERY", "PCS", None, "860", "790"),
    ("TEA-400", "Black Tea 400 g", "GROCERY", "PCS", None, "240", "195"),
    ("SALT-1", "Iodised Salt 1 kg", "GROCERY", "PCS", None, "42", "33"),
    ("NOOD-8", "Instant Noodles 8-pack", "GROCERY", "PCS", None, "160", "128"),
    ("BISC-1", "Cream Biscuits", "GROCERY", "PCS", None, "30", "22"),
    ("SOAP-1", "Bath Soap", "HOUSEHOLD", "PCS", None, "65", "48"),
    ("DET-1", "Detergent Powder 1 kg", "HOUSEHOLD", "PCS", None, "190", "150"),
    ("WATER-2", "Drinking Water 2 L", "BEVERAGE", "PCS", None, "35", "24"),
    ("JUICE-1", "Mango Juice 1 L", "BEVERAGE", "PCS", None, "140", "105"),
    ("EGG-12", "Eggs (dozen)", "GROCERY", "PCS", None, "150", "126"),
]

# code, name, phone, credit limit (None = unlimited)
# Approximate neighbourhood coordinates for the demo customers (core plan 31): where a delivery man would head. Real
# customers get theirs typed in, taken from the phone's location or picked on a map; these only make the demo show a pin.
CUSTOMER_POINTS = {
    "SHOP-GULSHAN": ("23.7925", "90.4078", "DEVICE", "9.5"),
    "SHOP-BANANI": ("23.7940", "90.4043", "DEVICE", "14.0"),
    "SHOP-DHANMONDI": ("23.7461", "90.3742", "MAP", None),
    "SHOP-MIRPUR": ("23.8069", "90.3687", "MANUAL", None),
    "SHOP-UTTARA": ("23.8759", "90.3795", "MAP", None),
    "HOTEL-SEAGULL": ("23.7330", "90.4172", "MANUAL", None),
    "HOTEL-RIVERVIEW": ("23.7089", "90.4066", "MANUAL", None),
    "REST-KACCHI": ("23.7512", "90.3768", "DEVICE", "21.0"),
    "REST-CAFE": ("23.7806", "90.4163", "MAP", None),
    "SCHOOL-SUNRISE": ("23.8223", "90.3654", "MANUAL", None),
    "OFFICE-TOWER": ("23.7330", "90.4172", "LINK", None),
    "SHOP-AGRABAD": ("22.3261", "91.8123", "MAP", None),
    "SHOP-GEC": ("22.3594", "91.8212", "DEVICE", "11.0"),
    "HOSP-CARE": ("23.7389", "90.3960", "MANUAL", None),
}

CUSTOMERS = [
    ("WALKIN", "Walk-in Customer", "01700000001", None),
    ("SHOP-GULSHAN", "Gulshan Corner Store", "01711000101", "50000"),
    ("SHOP-BANANI", "Banani Mini Mart", "01711000102", "40000"),
    ("SHOP-DHANMONDI", "Dhanmondi Daily Needs", "01711000103", "60000"),
    ("SHOP-MIRPUR", "Mirpur Family Store", "01711000104", "30000"),
    ("SHOP-UTTARA", "Uttara Super Shop", "01711000105", "80000"),
    ("HOTEL-SEAGULL", "Seagull Hotel", "01811000201", "150000"),
    ("HOTEL-RIVERVIEW", "Riverview Guest House", "01811000202", "70000"),
    ("REST-KACCHI", "Kacchi Bhai Restaurant", "01911000301", "90000"),
    ("REST-CAFE", "Cafe Aroma", "01911000302", "35000"),
    ("SCHOOL-SUNRISE", "Sunrise School Canteen", "01611000401", "45000"),
    ("OFFICE-TOWER", "Tower Office Pantry", "01611000402", "25000"),
    ("SHOP-AGRABAD", "Agrabad General Store", "01511000501", "40000"),
    ("SHOP-GEC", "GEC Circle Mart", "01511000502", "30000"),
    ("HOSP-CARE", "CareWell Hospital Kitchen", "01311000601", "120000"),
]

SUPPLIERS = [
    ("FARM-SAVAR", "Savar Dairy Farm", 15), ("COOP-PABNA", "Pabna Milk Cooperative", 30),
    ("MILL-NARAYAN", "Narayanganj Flour Mills", 30), ("RICE-DINAJ", "Dinajpur Rice Traders", 21),
    ("OIL-CTG", "Chattogram Edible Oils", 30), ("TEA-SYLHET", "Sylhet Tea Estates", 45),
    ("HOME-CARE", "HomeCare Products Ltd", 30), ("BEV-DHAKA", "Dhaka Beverage Co", 15),
]


def set_price(api, organization, product, price):
    """Catalog price: set when absent, left alone when already right, updated (with its ETag) when not."""
    try:
        current = api.get(f"/api/v1/products/{product}/price", organizationId=organization)
    except ApiError as e:
        if e.status != 404:
            raise
        current = None
    if current is not None and Decimal(str(current["price"])) == Decimal(str(price)):
        return
    api.put(f"/api/v1/products/{product}/price", {"organizationId": organization, "price": price},
            if_match=None if current is None else current["version"])


def main():
    host = urllib.parse.urlparse(API).hostname
    if host not in ("localhost", "127.0.0.1") and os.environ.get("DEMO_ALLOW_REMOTE") != "yes":
        fail(f"refusing to load demo data into {API}: only localhost unless DEMO_ALLOW_REMOTE=yes.")
    password = os.environ.get("DEMO_ADMIN_PASSWORD")
    if not password:
        fail("set DEMO_ADMIN_PASSWORD to the bootstrap admin's password (the one `make run` started with).")

    state = load_state()
    tl = Timeline(base_time(state), state)
    save_state(state)

    print(f"Loading the demo company into {API}")
    anonymous = Client()
    try:
        tokens = anonymous.post("/api/v1/auth/login", {"username": os.environ.get("DEMO_ADMIN_USERNAME", "admin"),
                                                      "password": password})
    except ApiError as e:
        fail(f"admin sign-in failed — {e}")
    api = Client(tokens["accessToken"])

    # ---- organization: found by code, else created (the default chart and fiscal year come with it)
    org = next((o for o in api.get("/api/v1/organizations") if o["code"] == "DEMO"), None)
    if org is None:
        org = api.post("/api/v1/organizations", {"code": "DEMO", "name": "Padma Distribution Ltd",
                                                "legalName": "Padma Distribution Limited", "timezone": "Asia/Dhaka"})
        step("organization DEMO created — chart of accounts and fiscal year created with it")
    else:
        step("organization DEMO found — continuing (every create below replays)")
    o = org["id"]

    # Core plan 25: three trees. The organization is the legal company; org units say who is responsible
    # (regions and areas); locations say where things physically are (a shop, a warehouse, a back room).
    # A location is operated by an org unit, and a grant at an org unit covers everything it operates.
    types = {t["code"]: t["id"] for t in api.get(f"/api/v1/organizations/{o}/location-types")}

    def org_unit(code, name, kind, parent=None):
        body = {"organizationId": o, "code": code, "name": name, "kind": kind}
        if parent:
            body["parentOrgUnitId"] = parent
        return api.post("/api/v1/org-units", body, key=f"orgunit:{code}")["id"]

    regions = {"DHAKA": org_unit("DHAKA", "Region Dhaka", "REGION"),
               "CTG-R": org_unit("CTG-R", "Region Chattogram", "REGION")}
    areas = {"GULSHAN": org_unit("GULSHAN", "Area Gulshan", "AREA", regions["DHAKA"])}

    def location(code, name, type_code, org_unit_id=None, parent=None, phone=None, new_org_unit=None,
                 capabilities=None):
        body = {"organizationId": o, "code": code, "name": name, "locationTypeId": types[type_code]}
        if phone:
            body["phone"] = phone
        if parent:
            body["parentLocationId"] = parent
        if org_unit_id:
            body["operatedByOrgUnitId"] = org_unit_id
        if new_org_unit:
            body["newOrgUnit"] = new_org_unit
        if capabilities:
            body["capabilities"] = capabilities
        return api.post("/api/v1/locations", body, key=f"location:{code}")["id"]

    # Stores sell and hold their own stock; warehouses store. Neither owns the other, and stock moves
    # between any two locations by transfer. A store's back room is a location of its own, inside it.
    stores = {
        "WHS": location("WHS", "Dhaka Wholesale", "STORE", regions["DHAKA"], phone="0255001100"),
        # One call makes the shop and its own store org unit under the Gulshan area.
        "GUL": location("GUL", "Gulshan Shop", "STORE", phone="0255001101",
                        new_org_unit={"kind": "BRANCH", "code": "GUL-B", "name": "Gulshan Branch",
                                      "parentOrgUnitId": areas["GULSHAN"]}),
        "CTG": location("CTG", "Chattogram Shop", "STORE", regions["CTG-R"], phone="0231002200"),
    }
    warehouses = {
        # The distribution centre also sells to businesses: a warehouse type holds and receives by default, and
        # "sells" is just one more capability switched on for this location - no new kind of place (rule 20).
        "CENTRAL": location("CENTRAL", "Central Warehouse", "WAREHOUSE", regions["DHAKA"],
                            capabilities=["HOLD_STOCK", "RECEIVE", "SELL"]),
        "COLD": location("COLD", "Cold Storage", "COLD_STORAGE", regions["DHAKA"]),
        "MFG": location("MFG", "Manufacturing Wing", "PRODUCTION", regions["DHAKA"]),
    }
    location("GUL-BK", "Gulshan Back Room", "STOCK_ROOM", parent=stores["GUL"])
    # Head office: a place people work, with no stock, no sales and no receiving - an OFFICE has no capabilities.
    location("HQ", "Head Office", "OFFICE", regions["DHAKA"], phone="0255001000")
    places = {**stores, **warehouses}
    step(f"2 regions and an area; {len(stores)} shops (they sell, each with its own stock), "
         f"{len(warehouses)} warehouses (the central one also sells to businesses), a back room inside the "
         f"Gulshan shop, and a head office that holds no stock")

    # ---- catalog. Units are global: reuse one with the code if it already exists.
    existing_units = {u["code"]: u["id"] for u in api.get("/api/v1/uoms", limit=200)["items"]}
    units = {code: existing_units.get(code) or api.post("/api/v1/uoms", {"organizationId": o, "code": code, "name": name},
                                                         key=f"uom:{code}")["id"]
             for code, name in UNITS}
    categories = {code: api.post("/api/v1/categories", {"organizationId": o, "code": code, "name": name},
                                 key=f"category:{code}")["id"] for code, name in CATEGORIES}
    products = {}
    for code, name, category, unit, shelf_life, price, cost in PRODUCTS:
        body = {"organizationId": o, "code": code, "name": name, "categoryId": categories[category],
                "baseUomId": units[unit]}
        if shelf_life:
            body.update({"batchTracked": True, "shelfLifeDays": shelf_life})
        products[code] = {"id": api.post("/api/v1/products", body, key=f"product:{code}")["id"], "unit": unit,
                          "tracked": bool(shelf_life), "price": price, "cost": cost}
        set_price(api, o, products[code]["id"], price)
    api.post(f"/api/v1/products/{products['MILK-1L']['id']}/conversions",
             {"fromUomId": units["CRATE"], "toUomId": units["L"], "factor": 12}, key="conversion:MILK-1L:CRATE")
    step(f"{len(units)} units, {len(categories)} categories, {len(products)} products with prices, 1 unit conversion")

    customers = {code: api.post("/api/v1/customers", dict({"organizationId": o, "code": code, "name": name,
                                                           "stage": "CUSTOMER", "phone": phone, "paymentTermsDays": 15},
                                                          **({"creditLimit": limit} if limit else {})),
                                key=f"customer:{code}")["id"]
                 for code, name, phone, limit in CUSTOMERS}
    for code, (latitude, longitude, source, accuracy) in CUSTOMER_POINTS.items():
        # A shipping address that holds nothing but its place on the map: enough for the delivery man's "Open in Maps".
        api.post(f"/api/v1/customers/{customers[code]}/addresses",
                 {"addressType": "SHIPPING", "isDefault": True,
                  "point": dict({"latitude": latitude, "longitude": longitude, "source": source},
                                **({"accuracyMeters": accuracy} if accuracy else {}))},
                 key=f"address:{code}")
    for customer, product, price in [("HOTEL-SEAGULL", "MILK-1L", "90"), ("HOTEL-SEAGULL", "BUT-200", "265"),
                                     ("REST-KACCHI", "GHEE-400", "620"), ("SHOP-UTTARA", "RICE-5", "405")]:
        api.post("/api/v1/customer-prices", {"organizationId": o, "customerId": customers[customer],
                                             "productId": products[product]["id"],
                                             "uomId": units[products[product]["unit"]], "unitPrice": price,
                                             # In force from the start of the timeline, before any order.
                                             "effectiveFrom": tl.at(0)},
                 key=f"price:{customer}:{product}")
    suppliers = {code: api.post("/api/v1/suppliers", {"organizationId": o, "code": code, "name": name,
                                                      "paymentTermsDays": terms}, key=f"supplier:{code}")["id"]
                 for code, name, terms in SUPPLIERS}
    step(f"{len(customers)} customers (4 with their own prices, {len(CUSTOMER_POINTS)} with a place on the map), {len(suppliers)} suppliers")

    # ---- opening stock. Every place that holds goods starts with its own: the warehouses are the
    # stores, and each store opens with a shelf of its own (dairy by batch where it sells dairy).
    def opening(place, code, quantity):
        p = products[code]
        body = {"locationId": places[place], "productId": p["id"], "quantity": quantity, "unitCost": p["cost"],
                "reasonCode": "OPENING_BALANCE", "occurredAt": tl.at(0)}
        if p["tracked"]:
            body["batchId"] = batches[code]
        api.post("/api/v1/inventory/adjustments", body, key=f"opening:{place}:{code}")

    batches = {}
    for code, p in products.items():
        if p["tracked"]:
            batches[code] = api.post("/api/v1/inventory/batches", {
                "productId": p["id"], "batchNo": f"{code}-OPEN", "manufacturedOn": tl.day(0),
                "expiresOn": (tl.base + timedelta(days=45)).date().isoformat()}, key=f"batch:{code}:OPEN")["id"]
    for code, p in products.items():
        if p["tracked"]:
            for place, quantity in [("COLD", 200), ("WHS", 60), ("GUL", 30)]:
                opening(place, code, quantity)
        else:
            for place, quantity in [("CENTRAL", 400), ("WHS", 150), ("GUL", 40), ("CTG", 40)]:
                opening(place, code, quantity)
    step("opening stock: the cold store and the central warehouse, and a shelf of its own at every store")

    # ---- purchasing. Buying belongs to the company, so a purchase order, a bill or a payment names no
    # store; only the receipt says where the goods landed — a warehouse, or a shop taking them straight
    # in. Received and billed and part-paid; approved and part-received; draft; and one bought straight
    # into a shop.
    def purchase_order(tag, supplier, lines, slot):
        return api.post("/api/v1/purchase-orders", {
            "organizationId": o, "supplierId": suppliers[supplier], "occurredAt": tl.at(slot),
            "lines": [{"productId": products[c]["id"], "uomId": units[products[c]["unit"]], "quantity": q,
                       "unitCost": products[c]["cost"]} for c, q in lines]}, key=f"po:{tag}")

    po1 = purchase_order("rice-oil", "RICE-DINAJ", [("RICE-5", 60), ("OIL-5", 40)], 1)
    api.post(f"/api/v1/purchase-orders/{po1['id']}/approve", key="po:rice-oil:approve")
    grn1 = api.post("/api/v1/goods-receipts", {
        "purchaseOrderId": po1["id"], "locationId": warehouses["CENTRAL"], "occurredAt": tl.at(2),
        "lines": [{"purchaseOrderLineId": line["id"], "uomId": line["uomId"], "quantity": line["orderedQuantity"],
                   "unitCost": line["unitCost"]} for line in po1["lines"]]}, key="grn:rice-oil")
    bill = api.post("/api/v1/supplier-invoices", {
        "organizationId": o, "supplierId": suppliers["RICE-DINAJ"],
        "supplierInvoiceNo": "DRT-2291", "invoiceDate": tl.day(3), "occurredAt": tl.at(3),
        "lines": [{"goodsReceiptLineId": line["id"], "quantity": line["quantity"], "unitCost": line["unitCost"]}
                  for line in grn1["lines"]]}, key="bill:rice-oil")
    api.post("/api/v1/supplier-payments", {
        "organizationId": o, "supplierId": suppliers["RICE-DINAJ"], "amount": "30000",
        "paymentMethod": "BANK_TRANSFER", "reference": "TT-58811", "occurredAt": tl.at(4),
        "paidDocumentType": "SUPPLIER_INVOICE", "paidDocumentId": bill["id"]}, key="pay:rice-oil")
    po2 = purchase_order("tea-home", "TEA-SYLHET", [("TEA-400", 100)], 5)
    api.post(f"/api/v1/purchase-orders/{po2['id']}/approve", key="po:tea-home:approve")
    api.post("/api/v1/goods-receipts", {
        "purchaseOrderId": po2["id"], "locationId": warehouses["CENTRAL"], "occurredAt": tl.at(6),
        "lines": [{"purchaseOrderLineId": po2["lines"][0]["id"], "uomId": po2["lines"][0]["uomId"], "quantity": 40,
                   "unitCost": po2["lines"][0]["unitCost"]}]}, key="grn:tea-home")
    purchase_order("detergent", "HOME-CARE", [("DET-1", 50), ("SOAP-1", 120)], 7)
    # Gulshan buys its own local milk off a farm cart: received at the shop, so it belongs to the shop.
    api.post("/api/v1/direct-purchases", {
        "organizationId": o, "locationId": stores["GUL"], "supplierId": suppliers["FARM-SAVAR"],
        "occurredAt": tl.at(6), "lines": [{"productId": products["MILK-1L"]["id"], "uomId": units["L"],
                                          "quantity": 40, "unitCost": "70"}]}, key="dp:gul-milk")
    step("purchase orders — received, billed and part-paid; approved and part-received; a draft; "
         "and a shop buying milk straight into its own stock")

    # ---- moving stock between places, one transfer in every state (core plan 23). The warehouse
    # sends, the store receives; a store can also send to a store, or a warehouse to a warehouse.
    def transfer(tag, mode, source, target, code, quantity, slot):
        return api.post("/api/v1/stock-transfers", {
            "mode": mode, "fromLocationId": places[source], "toLocationId": places[target], "occurredAt": tl.at(slot),
            "lines": [{"productId": products[code]["id"], "quantity": quantity}]}, key=f"transfer:{tag}")

    received = transfer("shortage", "SEND", "CENTRAL", "GUL", "RICE-5", 40, 6)
    api.post(f"/api/v1/stock-transfers/{received['id']}/receive",
             {"occurredAt": tl.at(7), "lines": [{"lineNo": 1, "quantity": 38}]}, key="transfer:shortage:receive")
    transfer("on-the-road", "SEND", "CENTRAL", "CTG", "OIL-5", 20, 7)
    transfer("asked-for", "REQUEST", "CENTRAL", "GUL", "TEA-400", 30, 7)
    refused = transfer("refused", "REQUEST", "CENTRAL", "CTG", "SUGAR", 500, 7)
    api.post(f"/api/v1/stock-transfers/{refused['id']}/reject", key="transfer:refused:reject")
    withdrawn = transfer("withdrawn", "REQUEST", "CENTRAL", "GUL", "BISC-1", 100, 7)
    api.post(f"/api/v1/stock-transfers/{withdrawn['id']}/cancel", key="transfer:withdrawn:cancel")
    asked = transfer("staged", "REQUEST", "CENTRAL", "WHS", "NOOD-8", 60, 7)
    api.post(f"/api/v1/stock-transfers/{asked['id']}/dispatch", {"occurredAt": tl.at(8), "lines": [
        {"lineNo": 1, "quantity": 60}]}, key="transfer:staged:dispatch")
    api.post(f"/api/v1/stock-transfers/{asked['id']}/receive", {"occurredAt": tl.at(8)}, key="transfer:staged:receive")
    between_shops = transfer("shop-to-shop", "SEND", "WHS", "GUL", "SUGAR", 20, 8)
    api.post(f"/api/v1/stock-transfers/{between_shops['id']}/receive", {"occurredAt": tl.at(8)}, key="transfer:shop-to-shop:receive")
    api.post("/api/v1/inventory/transfers", {"productId": products["EGG-12"]["id"], "quantity": 60,
                                             "fromLocationId": warehouses["CENTRAL"],
                                             "toLocationId": warehouses["COLD"], "occurredAt": tl.at(8)},
             key="transfer:instant")
    step("8 stock transfers: received with a shortage, on the road, asked for, refused, withdrawn, "
         "asked-dispatched-received, shop to shop, and one instant warehouse to warehouse")

    # ---- sales: an order at every stage at the wholesale store, plus counter sales in the shops.
    # A sale names a store and nothing else: it sells from that store's own stock.
    def sales_order(tag, customer, lines, slot, store="WHS", priced=True):
        """{@code priced=False} leaves unitPrice out, so the customer's own price (else the
        catalog's) applies — plan 16's pricing, shown on the Seagull Hotel order."""
        return api.post("/api/v1/sales-orders", {
            "organizationId": o, "locationId": places[store],
            "customerId": customers[customer], "occurredAt": tl.at(slot),
            "lines": [dict({"productId": products[c]["id"], "uomId": units[products[c]["unit"]], "quantity": q},
                           **({"unitPrice": products[c]["price"]} if priced else {})) for c, q in lines]},
            key=f"so:{tag}")

    def deliver(tag, order, fraction, slot):
        return api.post("/api/v1/deliveries", {
            "salesOrderId": order["id"], "occurredAt": tl.at(slot),
            "lines": [{"salesOrderLineId": line["id"], "quantity": str(round(Decimal(line["orderedQuantity"]) * Decimal(str(fraction))))}
                      for line in order["lines"]]}, key=f"delivery:{tag}")

    def invoice(tag, customer, delivery, slot, store="WHS"):
        return api.post("/api/v1/sales-invoices", {
            "organizationId": o, "locationId": places[store], "customerId": customers[customer], "occurredAt": tl.at(slot),
            "lines": [{"deliveryLineId": line["id"], "quantity": line["quantity"]} for line in delivery["lines"]]},
            key=f"invoice:{tag}")

    sales_order("draft", "SHOP-MIRPUR", [("SUGAR", 20), ("LENTIL", 15)], 8)
    confirmed = sales_order("confirmed", "SHOP-BANANI", [("RICE-5", 10), ("ATTA-2", 20)], 8)
    api.post(f"/api/v1/sales-orders/{confirmed['id']}/confirm", key="so:confirmed:confirm")
    partial = sales_order("partial", "HOTEL-RIVERVIEW", [("TEA-400", 20), ("SUGAR", 30)], 8)
    api.post(f"/api/v1/sales-orders/{partial['id']}/confirm", key="so:partial:confirm")
    deliver("partial", partial, 0.5, 9)
    paid = sales_order("paid", "SHOP-UTTARA", [("RICE-5", 15), ("OIL-5", 8), ("EGG-12", 10)], 9)
    api.post(f"/api/v1/sales-orders/{paid['id']}/confirm", key="so:paid:confirm")
    paid_invoice = invoice("paid", "SHOP-UTTARA", deliver("paid", paid, 1, 9), 10)
    api.post("/api/v1/customer-receipts", {
        "organizationId": o, "locationId": stores["WHS"], "customerId": customers["SHOP-UTTARA"],
        "amount": str(sum(Decimal(line["quantity"]) * Decimal(line["unitPrice"]) for line in paid_invoice["lines"]).quantize(Decimal("0.0001"))),
        "paymentMethod": "MOBILE_BANKING", "reference": "bKash TX8841", "occurredAt": tl.at(11),
        "paidDocumentType": "SALES_INVOICE", "paidDocumentId": paid_invoice["id"]}, key="receipt:paid")
    unpaid = sales_order("unpaid", "REST-KACCHI", [("NOOD-8", 30), ("SALT-1", 40)], 9)
    api.post(f"/api/v1/sales-orders/{unpaid['id']}/confirm", key="so:unpaid:confirm")
    invoice("unpaid", "REST-KACCHI", deliver("unpaid", unpaid, 1, 10), 10)
    cancelled = sales_order("cancelled", "OFFICE-TOWER", [("WATER-2", 50)], 9)
    api.post(f"/api/v1/sales-orders/{cancelled['id']}/cancel", key="so:cancelled:cancel")
    closed = sales_order("closed", "SCHOOL-SUNRISE", [("BISC-1", 100), ("JUICE-1", 40)], 9)
    api.post(f"/api/v1/sales-orders/{closed['id']}/confirm", key="so:closed:confirm")
    deliver("closed", closed, 0.5, 10)
    api.post(f"/api/v1/sales-orders/{closed['id']}/close", key="so:closed:close")
    dairy = sales_order("dairy", "HOTEL-SEAGULL", [("MILK-1L", 24), ("BUT-200", 10), ("YOG-500", 20)], 10,
                        priced=False)
    api.post(f"/api/v1/sales-orders/{dairy['id']}/confirm", key="so:dairy:confirm")
    invoice("dairy", "HOTEL-SEAGULL", deliver("dairy", dairy, 1, 11), 11)
    # A business-to-business sale from the distribution centre: it sells because its "sells" switch is on.
    b2b = sales_order("b2b", "SCHOOL-SUNRISE", [("RICE-5", 20), ("SALT-1", 30)], 10, store="CENTRAL")
    api.post(f"/api/v1/sales-orders/{b2b['id']}/confirm", key="so:b2b:confirm")
    invoice("b2b", "SCHOOL-SUNRISE", deliver("b2b", b2b, 1, 11), 11, store="CENTRAL")
    for n, (shop, items, paid_now) in enumerate([("GUL", [("MILK-500", 4), ("YOG-500", 2)], "440"),
                                                 ("CTG", [("EGG-12", 1), ("SALT-1", 2)], "234"),
                                                 ("CTG", [("SOAP-1", 3)], None)]):
        body = {"organizationId": o, "locationId": stores[shop], "customerId": customers["WALKIN"],
                "occurredAt": tl.at(11),
                "lines": [{"productId": products[c]["id"], "uomId": units[products[c]["unit"]], "quantity": q,
                           "unitPrice": products[c]["price"]} for c, q in items]}
        if paid_now:
            body.update({"amountPaidNow": paid_now, "paymentMethod": "CASH"})
        api.post("/api/v1/sales-orders/quick-sale", body, key=f"quick-sale:{n}")
    step("sales orders at every stage at the wholesale store (draft, confirmed, part-delivered, paid, unpaid, "
         "cancelled, closed, dairy), a business sale from the distribution centre and 3 counter sales in the shops")

    # ---- people. A store manager holds sales, money and stock rights at their own store; a
    # storekeeper at their own warehouse — and nothing at anyone else's (core plan 23). Everyone
    # also gets the company-wide reads they need to pick a customer or product.
    def role(code, name, permissions):
        return api.post(f"/api/v1/roles?organizationId={o}", {"code": code, "name": name, "permissions": permissions},
                        key=f"role:{code}")["id"]

    def assign(account, role_id, scope_type, scope_id):
        try:
            api.post(f"/api/v1/users/{account}/roles", {"roleId": role_id, "scopeType": scope_type, "scopeId": scope_id},
                     key=f"assign:{account}:{role_id}:{scope_id}")
        except ApiError as e:
            if e.code != "IDENTITY.ASSIGNMENT_EXISTS":
                raise

    roles = {
        "LOOKUPS": role("LOOKUPS", "Company-wide lookups", [
            "ORGANIZATION.READ", "ORGANIZATION.LOCATION_READ", "ORGANIZATION.ORG_UNIT_READ", "CATALOG.PRODUCT_READ",
            "CATALOG.CATEGORY_READ", "CATALOG.PRICE_READ", "CATALOG.UOM_READ", "CUSTOMER.READ", "SUPPLIER.READ"]),
        "STORE_MANAGER": role("STORE_MANAGER", "Store Manager", [
            "SALES.READ", "SALES.SELL", "SALES.RECEIVE", "SALES.MANAGE", "SALES.MANAGE_TEMPLATES",
            "INVENTORY.READ", "INVENTORY.ADJUST", "INVENTORY.TRANSFER_REQUEST", "INVENTORY.TRANSFER_RECEIVE",
            "INVENTORY.TRANSFER_DISPATCH", "PURCHASING.READ", "PURCHASING.RECEIVE", "PURCHASING.DIRECT_PURCHASE"]),
        "REGIONAL_MANAGER": role("REGIONAL_MANAGER", "Regional Manager", [
            "SALES.READ", "INVENTORY.READ", "INVENTORY.TRANSFER_REQUEST", "INVENTORY.TRANSFER_RECEIVE",
            "INVENTORY.TRANSFER_DISPATCH", "PURCHASING.READ", "ORGANIZATION.LOCATION_READ",
            "ORGANIZATION.ORG_UNIT_READ"]),
        "COUNTER": role("COUNTER", "Counter Sales", ["SALES.READ", "SALES.SELL", "SALES.RECEIVE", "INVENTORY.READ",
                                                     "INVENTORY.TRANSFER_REQUEST"]),
        "STOREKEEPER": role("STOREKEEPER", "Storekeeper", [
            "INVENTORY.READ", "INVENTORY.ADJUST", "INVENTORY.TRANSFER_REQUEST", "INVENTORY.TRANSFER_DISPATCH",
            "INVENTORY.TRANSFER_RECEIVE", "PURCHASING.READ", "PURCHASING.RECEIVE", "PURCHASING.DIRECT_PURCHASE"]),
        "ACCOUNTANT": role("ACCOUNTANT", "Accountant", [
            "ACCOUNTING.READ", "ACCOUNTING.POST", "ACCOUNTING.CLOSE_PERIOD", "SALES.READ", "SALES.RECEIVE",
            "PURCHASING.READ", "PURCHASING.INVOICE", "PURCHASING.PAY", "PURCHASING.MANAGE", "PURCHASING.APPROVE",
            "CUSTOMER.READ", "SUPPLIER.READ", "ORGANIZATION.READ"]),
    }
    people = state.setdefault("users", {})
    logins = []
    for username, display, grants in [
        ("demo.manager", "Rahim Uddin (Wholesale Store Manager)", [("LOOKUPS", "ORGANIZATION", o),
                                                                   ("STORE_MANAGER", "LOCATION", stores["WHS"])]),
        ("demo.shop", "Salma Khatun (Gulshan Shop Manager)", [("LOOKUPS", "ORGANIZATION", o),
                                                              ("STORE_MANAGER", "LOCATION", stores["GUL"])]),
        ("demo.counter", "Jamal Hossain (Chattogram Counter)", [("LOOKUPS", "ORGANIZATION", o),
                                                                ("COUNTER", "LOCATION", stores["CTG"])]),
        ("demo.store", "Karim Mia (Central Storekeeper)", [("LOOKUPS", "ORGANIZATION", o),
                                                           ("STOREKEEPER", "LOCATION", warehouses["CENTRAL"])]),
        # One grant at the Dhaka region covers every location it operates - the shops and warehouses in it,
        # and their back rooms - without being granted each one.
        ("demo.region", "Farhana Haque (Dhaka Regional Manager)", [("LOOKUPS", "ORGANIZATION", o),
                                                                  ("REGIONAL_MANAGER", "ORG_UNIT", regions["DHAKA"])]),
        # The distribution centre's own desk: sells to businesses there, and nowhere else.
        ("demo.dc", "Tahmina Rahman (Central DC Sales Desk)", [("LOOKUPS", "ORGANIZATION", o),
                                                              ("STORE_MANAGER", "LOCATION", warehouses["CENTRAL"])]),
        ("demo.accounts", "Nasrin Akter (Accountant)", [("ACCOUNTANT", "ORGANIZATION", o)]),
    ]:
        password_for = people.setdefault(username, secrets.token_urlsafe(12))
        save_state(state)
        user = api.post(f"/api/v1/users?organizationId={o}", {"username": username, "password": password_for,
                                                              "displayName": display}, key=f"user:{username}")
        for role_code, scope_type, scope_id in grants:
            assign(user["id"], roles[role_code], scope_type, scope_id)
        logins.append((username, password_for, display))
    step("6 roles, 7 users — each held at its own location, or at a region for the regional manager")

    print("\n✓ Demo company DEMO (Padma Distribution Ltd) is ready.\n")
    print(f"  {'username':<16} {'password':<20} who")
    print(f"  {os.environ.get('DEMO_ADMIN_USERNAME', 'admin'):<16} {'(yours)':<20} super admin")
    for username, pw, display in logins:
        print(f"  {username:<16} {pw:<20} {display}")
    print(f"\n  Passwords are kept in {STATE_FILE.relative_to(Path.cwd()) if STATE_FILE.is_relative_to(Path.cwd()) else STATE_FILE}"
          " (git-ignored); rerunning prints the same ones.")


if __name__ == "__main__":
    try:
        main()
    except ApiError as e:
        fail(f"the API refused a step — {e}")

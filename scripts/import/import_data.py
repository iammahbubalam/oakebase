#!/usr/bin/env python3
"""Go-live import: load a business's own sheets (CSV) into Oakebase through its public API.

    python3 scripts/import/import_data.py --api http://localhost:8080 --org MAIN --user admin --dir ./data            # check only
    python3 scripts/import/import_data.py --api http://localhost:8080 --org MAIN --user admin --dir ./data --apply    # really load

The password is read from the environment variable OAKEBASE_IMPORT_PASSWORD (never from the command line, never from a file here).
A CHECK run (the default) changes nothing: it validates every file and prints what an --apply run would do. Rehearse on a copy of the
database first (deploy/README.md, "Go-live import").

Files (all optional; a missing file is skipped), UTF-8, with a header row — see scripts/import/README.md and the sample/ folder:
    units.csv          code,name
    products.csv       code,name,unit,price,batch_tracked,barcode,brand
    customers.csv      code,name,phone,price_category,credit_limit,payment_terms_days,address
    suppliers.csv      code,name,phone,payment_terms_days,address
    opening_stock.csv  place,product,quantity,unit_cost,date          (batch-tracked products are not accepted here: enter them in the app)

Safe to re-run: a record whose code already exists is left alone (reported, never changed), and every write carries an Idempotency-Key
derived from what it writes. Opening stock is skipped for a product that already holds stock at that place, so a second run can never
count the same stock twice.

Standard library only; Python 3.9+.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, timezone
from decimal import Decimal, InvalidOperation
from pathlib import Path
from typing import Callable

DECIMAL = re.compile(r"^\d+(\.\d+)?$")
PHONE_SEPARATORS = re.compile(r"[\s\-.()]")
PHONE = re.compile(r"^\+?\d{6,15}$")
CODE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._\-/]{0,49}$")


@dataclass
class Report:
    problems: list[str] = field(default_factory=list)
    done: dict[str, int] = field(default_factory=dict)
    skipped: dict[str, int] = field(default_factory=dict)

    def problem(self, where: str, message: str) -> None:
        self.problems.append(f"{where}: {message}")

    def count(self, bucket: dict[str, int], kind: str) -> None:
        bucket[kind] = bucket.get(kind, 0) + 1


# ---------------------------------------------------------------- reading and checking the sheets (pure; no network)

def read_rows(path: Path) -> list[dict[str, str]]:
    with path.open(newline="", encoding="utf-8-sig") as handle:
        reader = csv.DictReader(handle)
        return [{(k or "").strip().lower(): (v or "").strip() for k, v in row.items()} for row in reader]


def need(row: dict[str, str], column: str) -> str:
    return row.get(column, "")


def check_decimal(value: str, scale: int) -> bool:
    if not DECIMAL.match(value):
        return False
    return len(value.partition(".")[2]) <= scale


def normalize_phone(value: str) -> str | None:
    """The backend's own notation: separators dropped, an optional leading +, 6-15 digits. None if it is not a phone number."""
    cleaned = PHONE_SEPARATORS.sub("", value)
    return cleaned if PHONE.match(cleaned) else None


def check_unique_codes(rows: list[dict[str, str]], file: str, report: Report, key: str = "code") -> None:
    seen: dict[str, int] = {}
    for line, row in enumerate(rows, start=2):
        code = need(row, key)
        if not code:
            report.problem(f"{file} line {line}", f"{key} is empty")
        elif not CODE.match(code):
            report.problem(f"{file} line {line}", f"{key} '{code}' has characters a code may not have (letters, digits, . _ - /)")
        elif code.lower() in seen:
            report.problem(f"{file} line {line}", f"{key} '{code}' repeats line {seen[code.lower()]}")
        else:
            seen[code.lower()] = line


def check_units(rows: list[dict[str, str]], report: Report) -> None:
    check_unique_codes(rows, "units.csv", report)
    for line, row in enumerate(rows, start=2):
        if not need(row, "name"):
            report.problem(f"units.csv line {line}", "name is empty")


def check_products(rows: list[dict[str, str]], report: Report) -> None:
    check_unique_codes(rows, "products.csv", report)
    for line, row in enumerate(rows, start=2):
        where = f"products.csv line {line}"
        if not need(row, "name"):
            report.problem(where, "name is empty")
        if not need(row, "unit"):
            report.problem(where, "unit is empty (the unit the stock is counted in, e.g. L, kg, pcs)")
        price = need(row, "price")
        if price and not check_decimal(price, 4):
            report.problem(where, f"price '{price}' is not a number with at most 4 decimals")
        flag = need(row, "batch_tracked").lower()
        if flag not in ("", "yes", "no", "true", "false", "1", "0"):
            report.problem(where, f"batch_tracked '{flag}' must be yes or no")


def check_parties(rows: list[dict[str, str]], file: str, report: Report) -> None:
    check_unique_codes(rows, file, report)
    for line, row in enumerate(rows, start=2):
        where = f"{file} line {line}"
        if not need(row, "name"):
            report.problem(where, "name is empty")
        phone = need(row, "phone")
        if phone and normalize_phone(phone) is None:
            report.problem(where, f"phone '{phone}' is not 6 to 15 digits")
        days = need(row, "payment_terms_days")
        if days and not days.isdigit():
            report.problem(where, f"payment_terms_days '{days}' is not a whole number")
        limit = need(row, "credit_limit")
        if limit and not check_decimal(limit, 4):
            report.problem(where, f"credit_limit '{limit}' is not a number with at most 4 decimals")
        category = need(row, "price_category").upper()
        if category and category not in ("BULK", "RETAIL", "KHUCHRA"):
            report.problem(where, f"price_category '{category}' must be BULK, RETAIL or KHUCHRA")


def check_opening_stock(
    rows: list[dict[str, str]], known_products: set[str], known_places: set[str], report: Report, batch_tracked: set[str]
) -> None:
    seen: dict[tuple[str, str], int] = {}
    for line, row in enumerate(rows, start=2):
        where = f"opening_stock.csv line {line}"
        place, product = need(row, "place"), need(row, "product")
        if not place or (known_places and place not in known_places):
            report.problem(where, f"place '{place}' is not a place code in the organization")
        if not product or (known_products and product not in known_products):
            report.problem(where, f"product '{product}' is not in products.csv or the organization")
        if product in batch_tracked:
            report.problem(where, f"product '{product}' is batch-tracked: enter its opening stock in the app, batch by batch")
        quantity = need(row, "quantity")
        if not check_decimal(quantity, 6) or Decimal(quantity or "0") <= 0:
            report.problem(where, f"quantity '{quantity}' must be above 0, with at most 6 decimals")
        cost = need(row, "unit_cost")
        if not check_decimal(cost, 4):
            report.problem(where, f"unit_cost '{cost}' is required (0 if it was free), with at most 4 decimals")
        date = need(row, "date")
        if date:
            try:
                datetime.strptime(date, "%Y-%m-%d")
            except ValueError:
                report.problem(where, f"date '{date}' must be YYYY-MM-DD")
        if (place, product) in seen:
            report.problem(where, f"{place}/{product} repeats line {seen[(place, product)]}")
        seen[(place, product)] = line


def idempotency_key(*parts: str) -> str:
    """The same write always has the same key, so a re-run replays instead of repeating."""
    return "import-" + hashlib.sha256("|".join(parts).encode()).hexdigest()[:40]


# ---------------------------------------------------------------- talking to the backend

class Api:
    def __init__(self, base: str) -> None:
        self.base = base.rstrip("/")
        self.token = ""

    def call(self, method: str, path: str, body: object | None = None, key: str | None = None, query: dict[str, str] | None = None):
        url = self.base + path + ("?" + urllib.parse.urlencode(query) if query else "")
        data = json.dumps(body).encode() if body is not None else None
        request = urllib.request.Request(url, data=data, method=method)
        request.add_header("Content-Type", "application/json")
        request.add_header("Accept", "application/json")
        request.add_header("X-Device-Id", "oakebase-import-script")  # the backend ties a sign-in to a device
        if self.token:
            request.add_header("Authorization", f"Bearer {self.token}")
        if key:
            request.add_header("Idempotency-Key", key)
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                text = response.read().decode()
                return response.status, (json.loads(text) if text else None)
        except urllib.error.HTTPError as error:
            text = error.read().decode()
            try:
                return error.code, json.loads(text)
            except json.JSONDecodeError:
                return error.code, {"message": text[:200]}

    def login(self, username: str, password: str) -> None:
        status, body = self.call("POST", "/api/v1/auth/login", {"username": username, "password": password})
        if status != 200:
            raise SystemExit(f"sign-in failed ({status}): {(body or {}).get('message', '')}")
        self.token = body["accessToken"]

    def get_all(self, path: str, query: dict[str, str]) -> list[dict]:
        items: list[dict] = []
        cursor = None
        while True:
            q = dict(query, limit="200")
            if cursor:
                q["cursor"] = cursor
            status, page = self.call("GET", path, query=q)
            if status != 200:
                raise SystemExit(f"GET {path} failed ({status}): {(page or {}).get('message', '')}")
            if isinstance(page, list):
                return page
            items += page["items"]
            cursor = page.get("nextCursor")
            if not cursor:
                return items


def items_of(body) -> list[dict]:
    """A list endpoint answers either a bare array or a page with `items`."""
    if isinstance(body, list):
        return body
    return (body or {}).get("items", [])


def find_by_code(api: Api, path: str, org_id: str, code: str) -> dict | None:
    status, page = api.call("GET", path, query={"organizationId": org_id, "q": code, "limit": "50"})
    if status != 200:
        return None
    return next((item for item in items_of(page) if item["code"].lower() == code.lower()), None)


# ---------------------------------------------------------------- the run

def run(args: argparse.Namespace) -> int:
    data = Path(args.dir)
    report = Report()
    files = {name: (data / f"{name}.csv") for name in ("units", "products", "customers", "suppliers", "opening_stock")}
    rows = {name: read_rows(path) for name, path in files.items() if path.exists()}
    if not rows:
        print(f"no CSV files in {data} (expected units.csv, products.csv, customers.csv, suppliers.csv, opening_stock.csv)")
        return 2

    if "units" in rows:
        check_units(rows["units"], report)
    if "products" in rows:
        check_products(rows["products"], report)
    if "customers" in rows:
        check_parties(rows["customers"], "customers.csv", report)
    if "suppliers" in rows:
        check_parties(rows["suppliers"], "suppliers.csv", report)

    password = os.environ.get("OAKEBASE_IMPORT_PASSWORD", "")
    api = Api(args.api)
    org_id, places = "", {}
    if password:
        api.login(args.user, password)
        status, orgs = api.call("GET", "/api/v1/organizations", query={"limit": "200"})
        org = next((o for o in items_of(orgs) if o["code"].lower() == args.org.lower()), None) if status == 200 else None
        if org is None:
            raise SystemExit(f"organization '{args.org}' not found for this user")
        org_id = org["id"]
        status, locations = api.call("GET", f"/api/v1/organizations/{org_id}/locations")
        places = {l["code"]: l["id"] for l in items_of(locations)} if status == 200 else {}
    elif args.apply:
        raise SystemExit("set OAKEBASE_IMPORT_PASSWORD (the password of --user) to apply")
    else:
        print("note: OAKEBASE_IMPORT_PASSWORD is not set — checking the sheets only, not against the organization")

    if "opening_stock" in rows:
        known_products = {r["code"] for r in rows.get("products", [])}
        batch_tracked = {r["code"] for r in rows.get("products", []) if r.get("batch_tracked", "").lower() in ("yes", "true", "1")}
        if org_id:
            # Products already in the organization count as known too.
            for item in api.get_all("/api/v1/products", {"organizationId": org_id}):
                known_products.add(item["code"])
                if item.get("batchTracked"):
                    batch_tracked.add(item["code"])
        check_opening_stock(rows["opening_stock"], known_products, set(places), report, batch_tracked)

    counts = {name: len(r) for name, r in rows.items()}
    print("sheets:", ", ".join(f"{n} {c}" for n, c in counts.items()))
    if report.problems:
        print(f"\n{len(report.problems)} problem(s) found — nothing was loaded:")
        for problem in report.problems:
            print("  -", problem)
        return 1
    if not args.apply:
        print("\ncheck passed: nothing was changed. Run again with --apply to load it.")
        return 0

    apply(api, org_id, places, rows, report, args)
    print("\nloaded:", ", ".join(f"{k} {v}" for k, v in sorted(report.done.items())) or "nothing new")
    if report.skipped:
        print("left alone (already there):", ", ".join(f"{k} {v}" for k, v in sorted(report.skipped.items())))
    if report.problems:
        print(f"\n{len(report.problems)} problem(s) while loading:")
        for problem in report.problems:
            print("  -", problem)
        return 1
    return 0


def apply(api: Api, org_id: str, places: dict[str, str], rows: dict[str, list[dict[str, str]]], report: Report, args: argparse.Namespace) -> None:
    # Units: global, by code. Products name theirs; missing ones are created.
    status, listing = api.call("GET", "/api/v1/uoms", query={"limit": "200"})
    units = {u["code"].lower(): u["id"] for u in items_of(listing)}
    wanted = {r["code"]: r.get("name") or r["code"] for r in rows.get("units", [])}
    for product in rows.get("products", []):
        wanted.setdefault(product["unit"], product["unit"])
    for code, name in wanted.items():
        if code.lower() in units:
            report.count(report.skipped, "units")
            continue
        status, body = api.call("POST", "/api/v1/uoms", {"organizationId": org_id, "code": code, "name": name}, key=idempotency_key("unit", org_id, code))
        if status in (200, 201):
            units[code.lower()] = body["id"]
            report.count(report.done, "units")
        else:
            report.problem(f"unit {code}", f"{status} {(body or {}).get('message', '')}")

    product_ids: dict[str, str] = {}
    for row in rows.get("products", []):
        code = row["code"]
        existing = find_by_code(api, "/api/v1/products", org_id, code)
        if existing:
            product_ids[code] = existing["id"]
            report.count(report.skipped, "products")
            continue
        body = {
            "organizationId": org_id, "code": code, "name": row["name"], "baseUomId": units.get(row["unit"].lower()),
            "batchTracked": row.get("batch_tracked", "").lower() in ("yes", "true", "1"),
        }
        if row.get("barcode"):
            body["barcode"] = row["barcode"]
        if row.get("brand"):
            body["brand"] = row["brand"]
        status, created = api.call("POST", "/api/v1/products", body, key=idempotency_key("product", org_id, code))
        if status not in (200, 201):
            report.problem(f"product {code}", f"{status} {(created or {}).get('message', '')}")
            continue
        product_ids[code] = created["id"]
        report.count(report.done, "products")
        if row.get("price"):
            status, answer = api.call("PUT", f"/api/v1/products/{created['id']}/price", {"organizationId": org_id, "price": f"{Decimal(row['price']):.4f}"}, key=idempotency_key("price", org_id, code, row["price"]))
            if status not in (200, 201):
                report.problem(f"price of {code}", f"{status} {(answer or {}).get('message', '')}")

    for kind, file, path in (("customers", "customers", "/api/v1/customers"), ("suppliers", "suppliers", "/api/v1/suppliers")):
        for row in rows.get(file, []):
            code = row["code"]
            if find_by_code(api, path, org_id, code):
                report.count(report.skipped, kind)
                continue
            body: dict = {"organizationId": org_id, "code": code, "name": row["name"]}
            if kind == "customers":
                body["stage"] = "CUSTOMER"
                if row.get("phone"):
                    body["phone"] = normalize_phone(row["phone"])
                if row.get("price_category"):
                    body["priceCategory"] = row["price_category"].upper()
                if row.get("credit_limit"):
                    body["creditLimit"] = f"{Decimal(row['credit_limit']):.4f}"
            if row.get("payment_terms_days"):
                body["paymentTermsDays"] = int(row["payment_terms_days"])
            status, created = api.call("POST", path, body, key=idempotency_key(kind, org_id, code))
            if status not in (200, 201):
                report.problem(f"{kind[:-1]} {code}", f"{status} {(created or {}).get('message', '')}")
                continue
            report.count(report.done, kind)
            if row.get("address"):
                address = {"addressType": "SHIPPING" if kind == "customers" else "REGISTERED", "address": {"line1": row["address"]}, "isDefault": True}
                status, answer = api.call("POST", f"{path}/{created['id']}/addresses", address, key=idempotency_key(kind, "address", org_id, code))
                if status not in (200, 201):
                    report.problem(f"address of {code}", f"{status} {(answer or {}).get('message', '')}")

    for row in rows.get("opening_stock", []):
        place_id, code = places[row["place"]], row["product"]
        product_id = product_ids.get(code) or (find_by_code(api, "/api/v1/products", org_id, code) or {}).get("id")
        if not product_id:
            report.problem(f"opening stock {row['place']}/{code}", "product not found")
            continue
        status, held = api.call("GET", "/api/v1/inventory/balances", query={"organizationId": org_id, "locationId": place_id, "productId": product_id, "limit": "5"})
        if status == 200 and any(Decimal(b["quantityOnHand"]) != 0 for b in items_of(held)):
            report.count(report.skipped, "opening stock")
            continue
        date = row.get("date") or datetime.now(timezone.utc).strftime("%Y-%m-%d")
        body = {
            "locationId": place_id, "productId": product_id, "quantity": f"{Decimal(row['quantity']):.6f}", "unitCost": f"{Decimal(row['unit_cost']):.4f}",
            "reasonCode": "OPENING_BALANCE", "occurredAt": f"{date}T00:00:00Z",
        }
        status, answer = api.call("POST", "/api/v1/inventory/adjustments", body, key=idempotency_key("opening", org_id, row["place"], code, date))
        if status in (200, 201):
            report.count(report.done, "opening stock")
        else:
            report.problem(f"opening stock {row['place']}/{code}", f"{status} {(answer or {}).get('message', '')}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Load a business's CSV sheets into Oakebase through its API.")
    parser.add_argument("--api", default="http://localhost:8080", help="the backend's address")
    parser.add_argument("--org", required=True, help="the organization's code")
    parser.add_argument("--user", default="admin", help="the user to sign in as")
    parser.add_argument("--dir", required=True, help="the folder with the CSV files")
    parser.add_argument("--apply", action="store_true", help="really load (without it, only check)")
    return run(parser.parse_args())


if __name__ == "__main__":
    sys.exit(main())

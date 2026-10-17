# Go-live import

Load a business's own sheets into Oakebase — units, products with their list prices, customers, suppliers, and **opening stock** — through the public API (so every rule of the system applies; nothing is written around it).

```bash
# 1. Prepare CSV files (UTF-8, a header row; Excel's "CSV UTF-8" export works). Start from scripts/import/sample/.
# 2. CHECK — validates every file and changes nothing:
OAKEBASE_IMPORT_PASSWORD='…' python3 scripts/import/import_data.py \
  --api https://erp.yourbusiness.com --org MAIN --user admin --dir ./my-sheets
# 3. Fix what it lists (file, line, reason). Repeat until it says "check passed".
# 4. LOAD:
OAKEBASE_IMPORT_PASSWORD='…' python3 scripts/import/import_data.py … --apply
```

The password comes only from the environment variable. `--org` is the organization's code; the places named in `opening_stock.csv` must already exist (Organization → Locations).

| File | Columns (header names) | Notes |
|---|---|---|
| `units.csv` | `code,name` | Units are global. A unit named in `products.csv` is created if missing. |
| `products.csv` | `code,name,unit,price,batch_tracked,barcode,brand` | `price` = list price per unit, up to 4 decimals. `batch_tracked` yes/no. |
| `customers.csv` | `code,name,phone,price_category,credit_limit,payment_terms_days,address` | Phone in any usual form (`01711-000111`); `price_category` BULK / RETAIL / KHUCHRA. |
| `suppliers.csv` | `code,name,phone,payment_terms_days,address` | |
| `opening_stock.csv` | `place,product,quantity,unit_cost,date` | `unit_cost` is required (0 if free) — it is what the books open the stock at. `date` is the day the books start (`YYYY-MM-DD`). **Batch-tracked products are refused here** — enter those in the app (Inventory → Opening stock), batch by batch. |

## Safe to run twice

A record whose code already exists is **left alone** (reported, never changed). Every write carries an `Idempotency-Key` made from what it writes. Opening stock for a product that already holds stock at that place is skipped, so a second run can never count stock twice.

## What it does not do

It does not change or delete anything that exists, does not import transactions (orders, invoices, payments — start those fresh from the opening day), and does not set customer prices per product (set those in the app or add them later). Opening *balances of money* owed by customers or to suppliers are entered as ordinary opening documents in the app so the books show where they came from.

## Rehearse

Restore a backup into a copy (`deploy/restore-check.sh` shows the steps), point `--api` at a backend running on the copy, run the check and the load, look at Inventory → Stock on hand and Accounting → Trial balance (debits must equal credits, and the Inventory account must equal the stock's value), then run it once for real.

Tests: `python3 -I -m unittest discover -s scripts/import/tests`.

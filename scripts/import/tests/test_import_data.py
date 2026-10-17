import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import import_data as imp  # noqa: E402


def rows(*lines):
    return [dict(zip(lines[0].split(","), line.split(","))) for line in lines[1:]]


class Checks(unittest.TestCase):
    def test_phone_is_normalized_like_the_backend(self):
        self.assertEqual(imp.normalize_phone("01711-000 111"), "01711000111")
        self.assertEqual(imp.normalize_phone("+880 1711 000111"), "+8801711000111")
        self.assertIsNone(imp.normalize_phone("12345"))
        self.assertIsNone(imp.normalize_phone("call me"))

    def test_decimals_are_exact_text_with_a_scale(self):
        self.assertTrue(imp.check_decimal("75", 4))
        self.assertTrue(imp.check_decimal("0.1234", 4))
        self.assertFalse(imp.check_decimal("0.12345", 4))
        self.assertFalse(imp.check_decimal("-1", 4))
        self.assertFalse(imp.check_decimal("1e3", 4))
        self.assertFalse(imp.check_decimal("1,5", 4))

    def test_product_sheet_problems_are_named_by_file_and_line(self):
        report = imp.Report()
        imp.check_products(
            rows(
                "code,name,unit,price,batch_tracked",
                "A,Milk,L,75,no",
                "A,Again,L,75,no",
                "B,,L,abc,maybe",
                "C d,Bad code,L,1,no",
            ),
            report,
        )
        text = "\n".join(report.problems)
        self.assertIn("products.csv line 3: code 'A' repeats line 2", text)
        self.assertIn("products.csv line 4: name is empty", text)
        self.assertIn("price 'abc'", text)
        self.assertIn("batch_tracked 'maybe'", text)
        self.assertIn("products.csv line 5: code 'C d' has characters", text)

    def test_a_good_sheet_has_no_problems(self):
        report = imp.Report()
        imp.check_products(rows("code,name,unit,price,batch_tracked", "A,Milk,L,75.5,yes", "B,Salt,KG,,"), report)
        imp.check_parties(rows("code,name,phone,price_category,credit_limit,payment_terms_days", "C1,Shop,01711-000111,bulk,50000,15"), "customers.csv", report)
        self.assertEqual(report.problems, [])

    def test_party_sheet_checks_phone_terms_limit_and_category(self):
        report = imp.Report()
        imp.check_parties(rows("code,name,phone,price_category,credit_limit,payment_terms_days", "C1,Shop,123,GOLD,lots,soon"), "customers.csv", report)
        text = "\n".join(report.problems)
        for expected in ("phone '123'", "payment_terms_days 'soon'", "credit_limit 'lots'", "price_category 'GOLD'"):
            self.assertIn(expected, text)

    def test_opening_stock_needs_known_place_and_product_a_cost_and_no_batches_and_no_repeats(self):
        report = imp.Report()
        imp.check_opening_stock(
            rows(
                "place,product,quantity,unit_cost,date",
                "GUL,MILK,10,52,2026-10-01",
                "GUL,MILK,5,52,2026-10-01",
                "XXX,MILK,10,52,",
                "GUL,NOPE,10,52,",
                "GUL,BATCHED,10,52,",
                "GUL,SALT,0,52,",
                "GUL,SALT,3,,2026-13-40",
            ),
            {"MILK", "SALT", "BATCHED"},
            {"GUL"},
            report,
            {"BATCHED"},
        )
        text = "\n".join(report.problems)
        for expected in (
            "repeats line 2",
            "place 'XXX'",
            "product 'NOPE'",
            "batch-tracked",
            "quantity '0'",
            "unit_cost '' is required",
            "date '2026-13-40'",
        ):
            self.assertIn(expected, text)

    def test_the_same_write_has_the_same_key_and_different_writes_differ(self):
        a = imp.idempotency_key("opening", "org", "GUL", "MILK", "2026-10-01")
        self.assertEqual(a, imp.idempotency_key("opening", "org", "GUL", "MILK", "2026-10-01"))
        self.assertNotEqual(a, imp.idempotency_key("opening", "org", "GUL", "SALT", "2026-10-01"))
        self.assertLessEqual(len(a), 60)

    def test_the_sample_sheets_pass_their_own_checks(self):
        sample = Path(__file__).resolve().parent.parent / "sample"
        report = imp.Report()
        imp.check_units(imp.read_rows(sample / "units.csv"), report)
        imp.check_products(imp.read_rows(sample / "products.csv"), report)
        imp.check_parties(imp.read_rows(sample / "customers.csv"), "customers.csv", report)
        imp.check_parties(imp.read_rows(sample / "suppliers.csv"), "suppliers.csv", report)
        products = {r["code"] for r in imp.read_rows(sample / "products.csv")}
        imp.check_opening_stock(imp.read_rows(sample / "opening_stock.csv"), products, set(), report, set())
        self.assertEqual(report.problems, [])

    def test_a_byte_order_mark_from_a_spreadsheet_export_is_tolerated(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "units.csv"
            path.write_bytes("﻿code,name\nL,Litre\n".encode("utf-8"))
            self.assertEqual(imp.read_rows(path), [{"code": "L", "name": "Litre"}])


class NothingToDo(unittest.TestCase):
    def test_an_empty_folder_is_not_a_silent_success(self):
        with tempfile.TemporaryDirectory() as folder:
            args = imp.argparse.Namespace(api="http://x", org="O", user="u", dir=folder, apply=False)
            self.assertEqual(imp.run(args), 2)


if __name__ == "__main__":
    unittest.main()

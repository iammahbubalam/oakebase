import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import {
  JOURNAL_FILTERS,
  journalFormDefaults,
  journalFormSchema,
  journalTotals,
  toCreateJournalRequest,
  type JournalFormValues,
} from "./schemas";

const line = (accountId: string, debit: string, credit: string) => ({
  accountId,
  debit,
  credit,
  description: "",
});
const valid = (over: Partial<JournalFormValues> = {}): JournalFormValues => ({
  ...journalFormDefaults("loc-1", "Asia/Dhaka"),
  occurredAt: "2026-10-10T13:36",
  lines: [line("a-cash", "100.5", ""), line("a-capital", "", "100.5")],
  ...over,
});
const issue = (v: JournalFormValues, path: string) =>
  journalFormSchema.safeParse(v).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("journal totals", () => {
  it("are exact and say when the sides agree", () => {
    expect(journalTotals([line("a", "0.1", ""), line("b", "0.2", ""), line("c", "", "0.3")])).toEqual({
      debit: "0.3000",
      credit: "0.3000",
      balanced: true,
    });
  });

  it("an empty or all-zero entry is not balanced (nothing to post)", () => {
    expect(journalTotals([line("a", "", ""), line("b", "", "")]).balanced).toBe(false);
  });

  it("a line that is not a valid amount yet counts as 0, so the live total never throws while typing", () => {
    const totals = journalTotals([line("a", "12.", ""), line("b", "", "abc")]);
    expect(totals.debit).toBe("0.0000");
    expect(totals.balanced).toBe(false);
  });
});

describe("manual journal form", () => {
  it("a balanced entry is valid", () => {
    expect(journalFormSchema.safeParse(valid()).success).toBe(true);
  });

  it("needs at least two lines", () => {
    expect(issue(valid({ lines: [line("a", "5", "")] }), "lines")).toBe("An entry needs at least two lines.");
  });

  it("a line is a debit or a credit, not both and not neither; amounts are above 0 with 4 decimals at most", () => {
    const one = (l: ReturnType<typeof line>) => valid({ lines: [l, line("b", "", "10")] });
    expect(issue(one(line("a", "5", "5")), "lines.0.credit")).toBe(
      "A line is a debit or a credit, not both.",
    );
    expect(issue(one(line("a", "", "")), "lines.0.debit")).toBe("Enter a debit or a credit.");
    expect(issue(one(line("a", "0", "")), "lines.0.debit")).toMatch(/above 0/);
    expect(issue(one(line("a", "1.23456", "")), "lines.0.debit")).toMatch(/above 0/);
    expect(issue(one(line("", "5", "")), "lines.0.accountId")).toBe("Choose an account.");
  });

  it("debits and credits must be equal, and the message says by how much", () => {
    const unbalanced = valid({ lines: [line("a", "100", ""), line("b", "", "99.9999")] });
    expect(issue(unbalanced, "lines")).toBe("Debits 100.0000 and credits 99.9999 must be equal.");
  });

  it("the request sends 0 on the empty side, full-scale amounts and the zone's instant", () => {
    const request = toCreateJournalRequest(valid(), "org-1", "Asia/Dhaka");
    expect(request).toMatchObject({
      organizationId: "org-1",
      locationId: "loc-1",
      occurredAt: "2026-10-10T07:36:00.000Z",
      sourceDocType: "MANUAL",
    });
    expect(request.lines).toMatchObject([
      { accountId: "a-cash", debit: "100.5000", credit: "0.0000" },
      { accountId: "a-capital", debit: "0.0000", credit: "100.5000" },
    ]);
  });
});

describe("a journal entry without a place", () => {
  it("is allowed (it belongs to the whole company) and sends no place", () => {
    const values = { ...valid(), locationId: "" };
    expect(journalFormSchema.safeParse(values).success).toBe(true);
    expect(toCreateJournalRequest(values, "org-1", "UTC").locationId).toBeUndefined();
  });
});

describe("journal URL filters", () => {
  it("keeps a known source type, a real id and plain dates; garbage reads as unfiltered", () => {
    const id = "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d";
    expect(
      parseSearchParams(JOURNAL_FILTERS, {
        sourceDocType: "MANUAL",
        accountId: id,
        from: "2026-10-01",
        to: "2026-10-31",
      }),
    ).toEqual({ sourceDocType: "MANUAL", accountId: id, from: "2026-10-01", to: "2026-10-31" });
    expect(
      parseSearchParams(JOURNAL_FILTERS, {
        sourceDocType: "NOPE",
        accountId: "x",
        from: "soon",
        to: "2026-02-30",
      }),
    ).toEqual({ sourceDocType: undefined, accountId: undefined, from: undefined, to: undefined });
  });
});

describe("tagging an entry", () => {
  it("sends the place and the org unit when chosen, and leaves them out when not", () => {
    expect(
      toCreateJournalRequest({ ...valid(), locationId: "loc-1", orgUnitId: "u-1" }, "org-1", "UTC"),
    ).toMatchObject({
      locationId: "loc-1",
      orgUnitId: "u-1",
    });
    const none = toCreateJournalRequest({ ...valid(), locationId: "", orgUnitId: "" }, "org-1", "UTC");
    expect(none.locationId).toBeUndefined();
    expect(none.orgUnitId).toBeUndefined();
  });

  it("the journal list narrows by place and org unit in the URL, ignoring anything that is not an id", () => {
    const id = "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d";
    expect(parseSearchParams(JOURNAL_FILTERS, { locationId: id, orgUnitId: id })).toMatchObject({
      locationId: id,
      orgUnitId: id,
    });
    expect(parseSearchParams(JOURNAL_FILTERS, { locationId: "x", orgUnitId: "y" })).toEqual({});
  });
});

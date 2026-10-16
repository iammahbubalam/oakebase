import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { JournalForm } from "./journal-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a) }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const props = {
  organizationId: "org-1",
  orgSlug: "demo",
  timeZone: "Asia/Dhaka",
  currency: "BDT",
  places: [{ id: "loc-1", label: "Head office (HO)" }],
  orgUnits: [{ id: "u-1", label: "North (N)", depth: 0 }],
  accounts: [
    { id: "a-cash", code: "1100", name: "Cash" },
    { id: "a-cap", code: "3000", name: "Share capital" },
  ],
};
const renderForm = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <JournalForm {...props} />
    </QueryClientProvider>,
  );
const row = (n: number) => screen.getByRole("group", { name: `Line ${n}` });
const fill = (n: number, account: string, debit: string, credit: string) => {
  fireEvent.change(within(row(n)).getByRole("combobox", { name: "Account" }), { target: { value: account } });
  fireEvent.change(within(row(n)).getByLabelText("Debit"), { target: { value: debit } });
  fireEvent.change(within(row(n)).getByLabelText("Credit"), { target: { value: credit } });
};

describe("JournalForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts with two empty lines and no place chosen (whole company); at least two lines always stay", () => {
    renderForm();
    expect(screen.getAllByRole("group", { name: /^Line / })).toHaveLength(2);
    expect((screen.getByLabelText(/^Place/) as HTMLSelectElement).value).toBe("");
    expect((screen.getByRole("button", { name: "Remove line 1" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("shows exact totals and says 'Balanced' only when the sides are equal", () => {
    renderForm();
    fill(1, "1100", "0.1", "");
    fill(2, "3000", "", "0.2");
    expect(screen.getByRole("status").textContent).toMatch(/Out by/);
    fill(2, "3000", "", "0.1");
    expect(screen.getByRole("status").textContent).toMatch(/Balanced/);
  });

  it("tags the entry with a place and an org unit when chosen, and with neither by default", async () => {
    POST.mockResolvedValue(ok({ id: "je-2", entryNo: "JE-000002" }));
    renderForm();
    expect((screen.getByLabelText(/^Org unit/) as HTMLSelectElement).value).toBe("");
    fireEvent.change(screen.getByLabelText(/^Place/), { target: { value: "loc-1" } });
    fireEvent.change(screen.getByLabelText(/^Org unit/), { target: { value: "u-1" } });
    fill(1, "1100", "10", "");
    fill(2, "3000", "", "10");
    fireEvent.click(screen.getByRole("button", { name: "Post entry" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    expect(POST.mock.calls[0]![1].body).toMatchObject({ locationId: "loc-1", orgUnitId: "u-1" });
  });

  it("the org unit choice is left out when the person can read no units", () => {
    render(
      <QueryClientProvider client={testQueryClient()}>
        <JournalForm {...props} orgUnits={[]} />
      </QueryClientProvider>,
    );
    expect(screen.queryByLabelText(/^Org unit/)).toBeNull();
  });

  it("a date too far ahead is refused on the date field", async () => {
    POST.mockResolvedValue(
      refused(422, { code: "COMMON.DATE_TOO_FAR_AHEAD", message: "x", correlationId: "c" }),
    );
    renderForm();
    fill(1, "1100", "10", "");
    fill(2, "3000", "", "10");
    fireEvent.click(screen.getByRole("button", { name: "Post entry" }));
    expect(await screen.findByText("That date is too far ahead. Check the year.")).toBeTruthy();
  });

  it("'Balance with a line' fills the missing amount on the other side", () => {
    renderForm();
    fill(1, "1100", "100", "");
    fireEvent.click(screen.getByRole("button", { name: "Balance with a line" }));
    expect((within(row(2)).getByLabelText("Credit") as HTMLInputElement).value).toBe("100");
  });

  it("posts a balanced entry with an Idempotency-Key and then opens it", async () => {
    POST.mockResolvedValue(ok({ id: "je-1", entryNo: "JE-000001" }));
    renderForm();
    fill(1, "1100", "100.5", "");
    fill(2, "3000", "", "100.5");
    fireEvent.click(screen.getByRole("button", { name: "Post entry" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/journal-entries");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body.lines).toMatchObject([
      { accountId: "a-cash", debit: "100.5000", credit: "0.0000" },
      { accountId: "a-cap", debit: "0.0000", credit: "100.5000" },
    ]);
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/accounting/journal/je-1"));
  });

  it("an unbalanced entry is refused on the form, before the request", async () => {
    renderForm();
    fill(1, "1100", "100", "");
    fill(2, "3000", "", "90");
    fireEvent.click(screen.getByRole("button", { name: "Post entry" }));
    expect(await screen.findByText(/Debits 100.0000 and credits 90.0000 must be equal/)).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("a closed period is refused on the date, and the lines are kept", async () => {
    POST.mockResolvedValue(
      refused(422, { code: "ACCOUNTING.PERIOD_CLOSED", message: "x", correlationId: "c" }),
    );
    renderForm();
    fill(1, "1100", "10", "");
    fill(2, "3000", "", "10");
    fireEvent.click(screen.getByRole("button", { name: "Post entry" }));
    expect(await screen.findByText(/period this date falls in is closed/)).toBeTruthy();
    expect((within(row(1)).getByLabelText("Debit") as HTMLInputElement).value).toBe("10");
    expect(push).not.toHaveBeenCalled();
  });

  it("shows what is wrong on each line when submitted empty (errors reach the lines)", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Post entry" }));
    expect((await screen.findAllByText("Choose an account.")).length).toBe(2);
    expect(screen.getAllByText("Enter a debit or a credit.").length).toBe(2);
  });
});

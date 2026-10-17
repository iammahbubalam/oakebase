import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import type { PickerOption } from "./option-picker.client";
import { SearchPicker, type SearchFn } from "./search-picker.client";

const all: PickerOption[] = [
  { id: "1", label: "Alice Rahman (C-001)", keys: ["C-001"] },
  { id: "2", label: "Alim Store (C-002)", keys: ["C-002"] },
  { id: "3", label: "Bashundhara Mart (C-003)", keys: ["C-003"] },
];
const matching = (text: string) =>
  all.filter(
    (o) =>
      !text ||
      o.label.toLowerCase().includes(text.toLowerCase()) ||
      o.keys?.some((k) => k.toLowerCase() === text.toLowerCase()),
  );

function Harness({
  search,
  onChange,
  selected,
  initial = "",
  keySuffix = "t",
}: {
  search: SearchFn<PickerOption>;
  onChange?: (id: string, option?: PickerOption) => void;
  selected?: PickerOption;
  initial?: string;
  keySuffix?: string;
}) {
  const [value, setValue] = useState(initial);
  return (
    <form onSubmit={(e) => e.preventDefault()}>
      <SearchPicker
        aria-label="Customer"
        queryKey={["customers", "org-1", keySuffix]}
        search={search}
        value={value}
        selected={selected}
        onChange={(id, option) => {
          setValue(id);
          onChange?.(id, option);
        }}
      />
      <output aria-label="value">{value}</output>
    </form>
  );
}

const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);
const box = () => screen.getByLabelText("Customer") as HTMLInputElement;
const type = (text: string) => fireEvent.change(box(), { target: { value: text } });
const labels = () => screen.queryAllByRole("option").map((o) => o.textContent);

describe("SearchPicker", () => {
  afterEach(cleanup);

  it("asks nothing until the box is used, then offers the first rows for empty text", async () => {
    const search = vi.fn(async (text: string) => matching(text));
    wrap(<Harness search={search} />);
    expect(search).not.toHaveBeenCalled();
    fireEvent.focus(box());
    await waitFor(() => expect(labels()).toHaveLength(3));
    expect(search).toHaveBeenCalledTimes(1);
    expect(search.mock.calls[0]?.[0]).toBe("");
  });

  it("fast typing asks the server once, for the final text", async () => {
    const search = vi.fn(async (text: string) => matching(text));
    wrap(<Harness search={search} />);
    fireEvent.focus(box());
    await waitFor(() => expect(labels()).toHaveLength(3));
    search.mockClear();
    type("b");
    type("ba");
    type("bas");
    await waitFor(() => expect(labels()).toEqual(["Bashundhara Mart (C-003)"]));
    expect(search.mock.calls.map((c) => c[0])).toEqual(["bas"]);
  });

  it("picking a suggestion reports the id and the whole option, and the box shows its label", async () => {
    const onChange = vi.fn();
    wrap(<Harness search={async (t) => matching(t)} onChange={onChange} />);
    fireEvent.focus(box());
    await waitFor(() => expect(labels()).toHaveLength(3));
    fireEvent.mouseDown(screen.getByRole("option", { name: /Alim/ }));
    expect(onChange).toHaveBeenLastCalledWith(
      "2",
      expect.objectContaining({ id: "2", label: "Alim Store (C-002)" }),
    );
    expect(box().value).toBe("Alim Store (C-002)");
    expect(screen.queryByRole("listbox")).toBeNull();
  });

  it("shows the label of a value it already stands for without any search", () => {
    const search = vi.fn(async (text: string) => matching(text));
    wrap(<Harness search={search} initial="3" selected={all[2]} />);
    expect(box().value).toBe("Bashundhara Mart (C-003)");
    expect(search).not.toHaveBeenCalled();
  });

  it("a code typed whole selects its row once the answer for that text arrives", async () => {
    const onChange = vi.fn();
    wrap(<Harness search={async (t) => matching(t)} onChange={onChange} />);
    type("c-002");
    await waitFor(() => expect(screen.getByLabelText("value").textContent).toBe("2"));
    expect(onChange).toHaveBeenCalledWith("2", expect.objectContaining({ id: "2" }));
  });

  it("leaving the box straight after typing still selects the one customer the text names", async () => {
    const onChange = vi.fn();
    wrap(<Harness search={async (t) => matching(t)} onChange={onChange} />);
    type("bashundhara");
    fireEvent.blur(box()); // tabbed on before the debounce or the answer
    await waitFor(() => expect(screen.getByLabelText("value").textContent).toBe("3"));
    await waitFor(() => expect(box().value).toBe("Bashundhara Mart (C-003)"));
    expect(onChange).toHaveBeenCalledWith("3", expect.objectContaining({ id: "3" }));
  });

  it("leaving the box with text that names nothing (or several) clears the text and selects nothing", async () => {
    wrap(<Harness search={async (t) => matching(t)} />);
    type("al"); // two customers
    fireEvent.blur(box());
    await waitFor(() => expect(box().value).toBe(""));
    expect(screen.getByLabelText("value").textContent).toBe("");
  });

  it("an ambiguous fragment selects nothing; changing the text of a chosen row clears it", async () => {
    wrap(<Harness search={async (t) => matching(t)} initial="1" selected={all[0]} />);
    type("al");
    await waitFor(() => expect(labels()).toHaveLength(2));
    expect(screen.getByLabelText("value").textContent).toBe("");
  });

  it("text that matches nothing says so, and leaves the value empty", async () => {
    wrap(<Harness search={async (t) => matching(t)} />);
    type("zzz");
    expect(await screen.findByText("No match for “zzz”.")).toBeTruthy();
    expect(screen.getByLabelText("value").textContent).toBe("");
  });

  it("an answer for old text never overwrites the answer for newer text", async () => {
    const pending = new Map<string, (rows: PickerOption[]) => void>();
    const search: SearchFn<PickerOption> = (text) => new Promise((resolve) => pending.set(text, resolve));
    wrap(<Harness search={search} />);
    fireEvent.focus(box());
    await waitFor(() => expect(pending.has("")).toBe(true));
    type("al");
    await waitFor(() => expect(pending.has("al")).toBe(true));
    type("bas");
    await waitFor(() => expect(pending.has("bas")).toBe(true));
    await act(async () => {
      pending.get("bas")?.(matching("bas"));
      pending.get("al")?.(matching("al")); // late
    });
    await waitFor(() => expect(labels()).toEqual(["Bashundhara Mart (C-003)"]));
    await new Promise((r) => setTimeout(r, 50));
    expect(labels()).toEqual(["Bashundhara Mart (C-003)"]); // and it stays so after the late answer settled
  });

  it("arrow keys move and Enter picks without submitting the form; Escape closes", async () => {
    const onChange = vi.fn();
    const submit = vi.fn();
    render(
      <QueryClientProvider client={testQueryClient()}>
        <form onSubmit={submit}>
          <Harness search={async (t) => matching(t)} onChange={onChange} />
        </form>
      </QueryClientProvider>,
    );
    fireEvent.focus(box());
    await waitFor(() => expect(labels()).toHaveLength(3));
    fireEvent.keyDown(box(), { key: "ArrowDown" });
    fireEvent.keyDown(box(), { key: "Enter" });
    expect(onChange).toHaveBeenLastCalledWith("2", expect.anything());
    expect(submit).not.toHaveBeenCalled();
    fireEvent.focus(box());
    await waitFor(() => expect(screen.getByRole("listbox")).toBeTruthy());
    fireEvent.keyDown(box(), { key: "Escape" });
    expect(screen.queryByRole("listbox")).toBeNull();
  });

  it("a refused read is said in words, not as a blank box", async () => {
    const search: SearchFn<PickerOption> = async () => {
      throw new ApiError(403, { code: "COMMON.FORBIDDEN", message: "no" });
    };
    wrap(<Harness search={search} keySuffix="forbidden" />);
    fireEvent.focus(box());
    expect(await screen.findByText("Not available to you.")).toBeTruthy();
  });

  it("any other failure offers a calm retry hint", async () => {
    const search: SearchFn<PickerOption> = async () => {
      throw new ApiError(500, { code: "COMMON.INTERNAL", message: "boom" });
    };
    wrap(<Harness search={search} keySuffix="broken" />);
    fireEvent.focus(box());
    expect(await screen.findByText("Couldn't search — try again.")).toBeTruthy();
  });
});

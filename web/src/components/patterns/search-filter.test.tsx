import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { PickerOption } from "./option-picker.client";
import { SearchFilter } from "./search-filter.client";

const replace = vi.fn();
let query = "locationId=w1";
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/acme/inventory/movements",
  useSearchParams: () => new URLSearchParams(query),
}));

const rows: PickerOption[] = [
  { id: "p1", label: "MILK-1L — Fresh milk", keys: ["MILK-1L"] },
  { id: "p2", label: "GHEE-500 — Ghee", keys: ["GHEE-500"] },
];
const search = async (text: string) =>
  rows.filter((r) => !text || r.label.toLowerCase().includes(text.toLowerCase()));

function renderFilter(props: Partial<React.ComponentProps<typeof SearchFilter>> = {}) {
  return render(
    <QueryClientProvider client={testQueryClient()}>
      <SearchFilter label="Product" param="productId" queryKey={["products"]} search={search} {...props} />
    </QueryClientProvider>,
  );
}
const box = () => screen.getByLabelText("Product") as HTMLInputElement;

afterEach(() => {
  cleanup();
  replace.mockReset();
  query = "locationId=w1";
});

describe("SearchFilter", () => {
  it("choosing a row puts its id in the address — not what was typed", async () => {
    renderFilter();
    fireEvent.change(box(), { target: { value: "ghee-500" } });
    await waitFor(() =>
      expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?locationId=w1&productId=p2", {
        scroll: false,
      }),
    );
  });

  it("text that names nothing does not touch the address while nothing is chosen", async () => {
    renderFilter();
    fireEvent.change(box(), { target: { value: "zzz" } });
    fireEvent.blur(box());
    await waitFor(() => expect(box().value).toBe(""));
    expect(replace).not.toHaveBeenCalled();
  });

  it("shows the name of the row the address already holds, and editing the box clears the filter", () => {
    query = "locationId=w1&productId=p1";
    renderFilter({ value: "p1", selected: rows[0] });
    expect(box().value).toBe("MILK-1L — Fresh milk");
    fireEvent.change(box(), { target: { value: "zzz" } });
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?locationId=w1", { scroll: false });
  });
});

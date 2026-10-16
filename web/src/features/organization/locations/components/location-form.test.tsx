import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { LocationFormContext, ManagedLocation } from "../screen";
import { LocationForm } from "./location-form.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn(), message: vi.fn() },
}));
const POST = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), PUT: (...a: unknown[]) => PUT(...a), GET: vi.fn() },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object, status = 200) => ({ data: body, response: new Response(null, { status }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const context: LocationFormContext = {
  organizationId: "org-1",
  types: [
    { id: "t-store", code: "STORE", name: "Shop", capabilities: ["HOLD_STOCK", "SELL", "RECEIVE"] },
    { id: "t-wh", code: "WAREHOUSE", name: "Warehouse", capabilities: ["HOLD_STOCK", "RECEIVE"] },
  ],
  parents: [
    { id: "shop", label: "Gulshan shop (GUL)", depth: 0 },
    { id: "back", label: "Back room (BR)", depth: 1 },
    { id: "wh", label: "Central (CEN)", depth: 0 },
  ],
  orgUnits: [{ id: "north", label: "North (N)", depth: 0 }],
  canTopLevel: true,
};

const shop: ManagedLocation = {
  id: "shop",
  code: "GUL",
  name: "Gulshan shop",
  label: "Gulshan shop (GUL)",
  typeCode: "STORE",
  typeName: "Shop",
  typeId: "t-store",
  capabilities: ["HOLD_STOCK", "SELL"],
  parentLocationId: null,
  parentLabel: null,
  orgUnitId: "north",
  operatedByOrgUnitId: "north",
  orgUnitName: "North",
  depth: 0,
  status: "ACTIVE",
  system: false,
  address: {
    line1: "12 Mirpur Road",
    line2: null,
    city: "Dhaka",
    district: null,
    postalCode: null,
    country: null,
  },
  phone: "0170",
  email: null,
  version: 4,
  descendantIds: ["back"],
  canEditBasics: true,
  canManageStructure: true,
};

const renderForm = (over: { place?: ManagedLocation; context?: LocationFormContext } = {}) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <LocationForm context={over.context ?? context} place={over.place} onDone={vi.fn()} />
    </QueryClientProvider>,
  );
const label = (name: RegExp | string) => screen.getByLabelText(name);
const checked = (name: string) => (screen.getByLabelText(new RegExp(`^${name}`)) as HTMLInputElement).checked;

describe("LocationForm — new place", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("choosing a type switches on what that type starts able to do", () => {
    renderForm();
    fireEvent.change(label(/^Type/), { target: { value: "t-wh" } });
    expect([checked("Holds stock"), checked("Sells"), checked("Receives goods")]).toEqual([
      true,
      false,
      true,
    ]);
    fireEvent.change(label(/^Type/), { target: { value: "t-store" } });
    expect(checked("Sells")).toBe(true);
  });

  it("makes a new org unit along with the place when asked, and sends one choice or the other, never both", async () => {
    POST.mockResolvedValue(ok({ id: "l-1", name: "Gulshan shop" }, 201));
    renderForm();
    fireEvent.change(label(/^Code/), { target: { value: "gul" } });
    fireEvent.change(label(/^Name/), { target: { value: "Gulshan shop" } });
    fireEvent.change(label(/^Type/), { target: { value: "t-store" } });
    fireEvent.change(label(/^Responsible org unit/), { target: { value: "__new__" } });
    fireEvent.change(label(/^Unit kind/), { target: { value: "Branch" } });
    fireEvent.change(label(/^Unit code/), { target: { value: "gul-b" } });
    fireEvent.change(label(/^Unit name/), { target: { value: "Gulshan branch" } });
    fireEvent.click(screen.getByRole("button", { name: "Create location" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/locations");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      code: "GUL",
      locationTypeId: "t-store",
      operatedByOrgUnitId: undefined,
      newOrgUnit: { kind: "BRANCH", code: "GUL-B", name: "Gulshan branch" },
      capabilities: ["HOLD_STOCK", "SELL", "RECEIVE"],
    });
    await waitFor(() => expect(success).toHaveBeenCalledWith("Gulshan shop created"));
  });

  it("a taken code is refused on the code field and everything typed stays", async () => {
    POST.mockResolvedValue(refused(409, { code: "LOCATION.CODE_TAKEN", message: "x", correlationId: "c" }));
    renderForm();
    fireEvent.change(label(/^Code/), { target: { value: "gul" } });
    fireEvent.change(label(/^Name/), { target: { value: "Gulshan shop" } });
    fireEvent.change(label(/^Type/), { target: { value: "t-store" } });
    fireEvent.click(screen.getByRole("button", { name: "Create location" }));
    expect(await screen.findByText("Another location here already uses this code.")).toBeTruthy();
    expect((label(/^Name/) as HTMLInputElement).value).toBe("Gulshan shop");
  });

  it("nothing is sent while the form is incomplete", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Create location" }));
    expect(await screen.findByText("Enter a code.")).toBeTruthy();
    expect(screen.getByText("Enter a name.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });
});

describe("LocationForm — changing a place", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("saves the whole record with the version shown as If-Match; the code cannot be edited", async () => {
    PUT.mockResolvedValue(ok({ ...shop, name: "Gulshan flagship", version: 5 }));
    renderForm({ place: shop });
    expect(screen.queryByLabelText(/^Code/)).toBeNull();
    fireEvent.change(label(/^Name/), { target: { value: "Gulshan flagship" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/locations/{id}");
    expect(init.params.path.id).toBe("shop");
    expect(init.params.header["If-Match"]).toBe('"4"');
    expect(init.body).toMatchObject({
      name: "Gulshan flagship",
      locationTypeId: "t-store",
      parentLocationId: undefined,
      operatedByOrgUnitId: "north",
      capabilities: ["HOLD_STOCK", "SELL"],
      phone: "0170",
    });
    expect(init.body.address.line1).toBe("12 Mirpur Road");
  });

  it("never offers the place itself or anything inside it as its new parent (that would be a loop)", () => {
    renderForm({ place: shop });
    const parents = Array.from((label(/^Inside/) as HTMLSelectElement).options).map((o) => o.value);
    expect(parents).toEqual(["", "wh"]);
  });

  it("a place's own manager sees where it sits and what it can do, but cannot change them — and the request carries them unchanged", async () => {
    PUT.mockResolvedValue(ok({ ...shop, version: 5 }));
    renderForm({ place: { ...shop, canManageStructure: false, parentLabel: null } });
    expect(screen.queryByLabelText(/^Type/)).toBeNull();
    expect(screen.queryByLabelText(/^Inside/)).toBeNull();
    expect(screen.queryByLabelText(/^Sells/)).toBeNull();
    expect(screen.getByText(/Only someone who manages what contains this place/)).toBeTruthy();
    const summary = within(screen.getByText("Can do").closest("dl")!);
    expect(summary.getByText("Holds stock, Sells")).toBeTruthy();
    fireEvent.change(label(/^Name/), { target: { value: "Gulshan flagship" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    expect(PUT.mock.calls[0]![1].body).toMatchObject({
      locationTypeId: "t-store",
      operatedByOrgUnitId: "north",
      capabilities: ["HOLD_STOCK", "SELL"],
    });
  });

  it("someone else saved first: the warning shows and nothing is lost", async () => {
    PUT.mockResolvedValue(
      refused(412, { code: "COMMON.VERSION_CONFLICT", message: "x", correlationId: "c" }),
    );
    renderForm({ place: shop });
    fireEvent.change(label(/^Name/), { target: { value: "Mine" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByText(/Someone else changed this place/)).toBeTruthy();
    expect((label(/^Name/) as HTMLInputElement).value).toBe("Mine");
  });

  it("a move that would make a loop is refused on the Inside field", async () => {
    PUT.mockResolvedValue(refused(409, { code: "LOCATION.PARENT_LOOP", message: "x", correlationId: "c" }));
    renderForm({ place: shop });
    fireEvent.change(label(/^Inside/), { target: { value: "wh" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByText(/can't be put inside itself/)).toBeTruthy();
  });
});

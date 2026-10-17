import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { CustomerAddressRow } from "../mappers";
import { CustomerAddresses } from "./customer-addresses";
import { AddressForm } from "./address-form.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn(), back: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
const PUT = vi.fn();
const DELETE = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      POST: (...a: unknown[]) => POST(...a),
      PUT: (...a: unknown[]) => PUT(...a),
      DELETE: (...a: unknown[]) => DELETE(...a),
    },
    unwrap: dataOrThrow,
  };
});
// The map itself is not under test here.
vi.mock("@/components/patterns/map-point-picker.client", () => ({ default: () => <div>map</div> }));

const reply = (status: number, body: object) =>
  status < 300
    ? { data: body, response: new Response(null, { status }) }
    : { error: body, response: new Response(null, { status }) };
const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);

const place = {
  latitude: "23.780600",
  longitude: "90.415000",
  source: "DEVICE" as const,
  accuracyMeters: "8.3",
  setAt: "2026-10-17T10:00:00Z",
  setBy: null,
};
const address = (over: Partial<CustomerAddressRow> = {}): CustomerAddressRow => ({
  id: "a1",
  customerId: "c1",
  addressType: "SHIPPING",
  address: { line1: "12 Mirpur Road" },
  formatted: "12 Mirpur Road",
  isDefault: true,
  point: null,
  version: 4,
  ...over,
});
const list = (
  rows: CustomerAddressRow[],
  props: { canManage: boolean; canLocate?: boolean; archived?: boolean },
) =>
  wrap(
    <CustomerAddresses
      organizationId="o1"
      customerId="c1"
      addresses={rows}
      archived={props.archived ?? false}
      {...props}
    />,
  );

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("an address's place on the map", () => {
  it("a saved place offers Open in Maps and says how it was taken; an address without one offers nothing", () => {
    list([address({ point: place }), address({ id: "a2", address: { line1: "Godown" } })], {
      canManage: false,
      canLocate: false,
    });
    const links = screen.getAllByRole("link", { name: "Open in Maps" });
    expect(links).toHaveLength(1);
    expect(links[0]!.getAttribute("href")).toContain("query=23.780600%2C90.415000");
    expect(screen.getByText(/Location taken from a phone, within about 8 m/)).toBeTruthy();
  });

  it("a person who may only locate sees the location button and not edit or delete; one who may only read sees neither", () => {
    list([address()], { canManage: false, canLocate: true });
    expect(screen.getByRole("button", { name: "Set location" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Edit address" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Delete address" })).toBeNull();
    cleanup();
    list([address()], { canManage: false, canLocate: false });
    expect(screen.queryByRole("button", { name: /location/i })).toBeNull();
  });

  it("an archived customer's addresses can be neither edited nor located", () => {
    list([address()], { canManage: true, canLocate: true, archived: true });
    expect(screen.queryByRole("button", { name: /Set location|Edit address/ })).toBeNull();
  });

  it("saves a pasted place with If-Match (the address version), the source, and says so", async () => {
    PUT.mockResolvedValue(reply(200, { id: "a1" }));
    list([address()], { canManage: false, canLocate: true });
    fireEvent.click(screen.getByRole("button", { name: "Set location" }));
    const dialog = await screen.findByRole("dialog");
    await within(dialog).findByRole("button", { name: "Save location" }); // the form body loads on demand
    fireEvent.change(within(dialog).getByLabelText(/Paste coordinates or a map link/), {
      target: { value: "https://www.google.com/maps/@23.7806,90.4150,17z" },
    });
    fireEvent.click(within(dialog).getByRole("button", { name: "Save location" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/addresses/{addressId}/point");
    expect(init.params.path).toEqual({ customerId: "c1", addressId: "a1" });
    expect(init.params.header["If-Match"]).toBe('"4"');
    expect(init.body).toEqual({
      latitude: "23.780600",
      longitude: "90.415000",
      source: "LINK",
      accuracyMeters: undefined,
    });
    await waitFor(() => expect(success).toHaveBeenCalledWith("Location saved"));
  });

  it("nothing is sent for an empty or impossible place — said at the field", async () => {
    list([address()], { canManage: false, canLocate: true });
    fireEvent.click(screen.getByRole("button", { name: "Set location" }));
    const dialog = await screen.findByRole("dialog");
    await within(dialog).findByRole("button", { name: "Save location" }); // the form body loads on demand
    fireEvent.click(within(dialog).getByRole("button", { name: "Save location" }));
    expect(await within(dialog).findByText(/Enter the place, or use one of the buttons/)).toBeTruthy();
    fireEvent.change(within(dialog).getByLabelText("Latitude"), { target: { value: "0" } });
    fireEvent.change(within(dialog).getByLabelText("Longitude"), { target: { value: "0" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Save location" }));
    expect(await within(dialog).findByText(/0, 0 is not a real place/)).toBeTruthy();
    expect(PUT).not.toHaveBeenCalled();
  });

  it("the server's refusal of a place lands at the latitude field in the catalog's words", async () => {
    PUT.mockResolvedValue(
      reply(422, { code: "CUSTOMER.GEO_POINT_INVALID", message: "x", correlationId: "c" }),
    );
    list([address()], { canManage: false, canLocate: true });
    fireEvent.click(screen.getByRole("button", { name: "Set location" }));
    const dialog = await screen.findByRole("dialog");
    await within(dialog).findByRole("button", { name: "Save location" }); // the form body loads on demand
    fireEvent.change(within(dialog).getByLabelText("Latitude"), { target: { value: "23.5" } });
    fireEvent.change(within(dialog).getByLabelText("Longitude"), { target: { value: "90.4" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Save location" }));
    expect(await within(dialog).findByText(/The map location is not usable/)).toBeTruthy();
  });

  it("removing a saved place asks first, then clears it with If-Match", async () => {
    DELETE.mockResolvedValue(reply(200, { id: "a1" }));
    list([address({ point: place })], { canManage: false, canLocate: true });
    fireEvent.click(screen.getByRole("button", { name: "Change location" }));
    const dialog = await screen.findByRole("dialog");
    await within(dialog).findByRole("button", { name: "Save location" }); // the form body loads on demand
    expect((within(dialog).getByLabelText("Latitude") as HTMLInputElement).value).toBe("23.780600");
    fireEvent.click(within(dialog).getByRole("button", { name: "Remove location" }));
    expect(await screen.findByText(/only its place on the map is taken off/)).toBeTruthy();
    expect(DELETE).not.toHaveBeenCalled();
    fireEvent.click(within(screen.getByRole("alertdialog")).getByRole("button", { name: "Remove location" }));
    await waitFor(() => expect(DELETE).toHaveBeenCalledTimes(1));
    expect(DELETE.mock.calls[0]![1].params.header["If-Match"]).toBe('"4"');
    await waitFor(() => expect(success).toHaveBeenCalledWith("Location removed"));
  });

  it("a new address can be created with only a place (a customer found in the field), sent as a point", async () => {
    POST.mockResolvedValue(reply(201, { id: "a9" }));
    wrap(<AddressForm organizationId="o1" customerId="c1" />);
    fireEvent.change(screen.getByLabelText("Latitude"), { target: { value: "23.5" } });
    fireEvent.change(screen.getByLabelText("Longitude"), { target: { value: "90.4" } });
    fireEvent.click(screen.getByRole("button", { name: "Add address" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    expect(POST.mock.calls[0]![1].body.point).toEqual({
      latitude: "23.5",
      longitude: "90.4",
      source: "MANUAL",
      accuracyMeters: undefined,
    });
  });

  it("a new address without a place sends no point at all; editing an address never offers or sends one", async () => {
    POST.mockResolvedValue(reply(201, { id: "a9" }));
    wrap(<AddressForm organizationId="o1" customerId="c1" />);
    fireEvent.click(screen.getByRole("button", { name: "Add address" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    expect(POST.mock.calls[0]![1].body.point).toBeUndefined();
    cleanup();
    PUT.mockResolvedValue(reply(200, { id: "a1" }));
    wrap(<AddressForm organizationId="o1" customerId="c1" initial={address({ point: place })} />);
    expect(screen.queryByLabelText("Latitude")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    expect(PUT.mock.calls[0]![1].body.point).toBeUndefined();
  });
});

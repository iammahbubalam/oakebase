import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { CustomerAddressRow, CustomerContactRow } from "../mappers";
import { AddressForm } from "./address-form.client";
import { ContactForm } from "./contact-form.client";
import { CustomerAddresses } from "./customer-addresses";
import { CustomerContacts } from "./customer-contacts";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn(), back: vi.fn() }) }));
const success = vi.fn();
const toastError = vi.fn();
vi.mock("sonner", () => ({
  toast: {
    success: (m: string) => success(m),
    error: (m: string) => toastError(m),
    info: vi.fn(),
  },
}));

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

const reply = (status: number, body: object) =>
  status < 300
    ? { data: body, response: new Response(null, { status }) }
    : { error: body, response: new Response(null, { status }) };

const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);

const sampleAddress: CustomerAddressRow = {
  id: "a1",
  customerId: "c1",
  addressType: "BILLING",
  address: {
    line1: "12 Mirpur Road",
    line2: "Flat 4B",
    city: "Dhaka",
    district: "Dhaka",
    postalCode: "1205",
    country: "BD",
  },
  formatted: "12 Mirpur Road, Flat 4B, Dhaka, Dhaka, 1205",
  isDefault: true,
  version: 2,
};

const sampleContact: CustomerContactRow = {
  id: "ct1",
  customerId: "c1",
  name: "Rahim Uddin",
  designation: "Operations Manager",
  phone: "01711000000",
  email: "rahim@example.com",
  primary: true,
  version: 3,
};

describe("AddressForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    PUT.mockReset();
    DELETE.mockReset();
    success.mockReset();
  });

  it("creates an address with Idempotency-Key and calls onDone", async () => {
    POST.mockResolvedValue(reply(201, { id: "a2", addressType: "SHIPPING" }));
    const onDone = vi.fn();
    wrap(<AddressForm organizationId="o1" customerId="c1" onDone={onDone} />);

    fireEvent.change(screen.getByLabelText(/^Address type/), { target: { value: "SHIPPING" } });
    fireEvent.change(screen.getByLabelText(/^Line 1/), { target: { value: "45 Gulshan Ave" } });
    fireEvent.change(screen.getByLabelText(/^City/), { target: { value: "Dhaka" } });
    fireEvent.change(screen.getByLabelText(/^Postal code/), { target: { value: "1212" } });
    fireEvent.click(screen.getByLabelText(/^Default address/));

    fireEvent.click(screen.getByRole("button", { name: "Add address" }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/addresses");
    expect(init.params.path).toEqual({ customerId: "c1" });
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({
      addressType: "SHIPPING",
      address: {
        line1: "45 Gulshan Ave",
        line2: undefined,
        city: "Dhaka",
        district: undefined,
        postalCode: "1212",
      },
      isDefault: true,
      defaultOrFalse: true,
    });
    expect(success).toHaveBeenCalledWith("Address added");
  });

  it("edits an address and sends If-Match header", async () => {
    PUT.mockResolvedValue(reply(200, { id: "a1", version: 3 }));
    const onDone = vi.fn();
    wrap(<AddressForm organizationId="o1" customerId="c1" initial={sampleAddress} onDone={onDone} />);

    expect(screen.getByLabelText(/^Line 1/)).toHaveValue("12 Mirpur Road");
    fireEvent.change(screen.getByLabelText(/^Line 1/), { target: { value: "14 Mirpur Road" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/addresses/{addressId}");
    expect(init.params.path).toEqual({ customerId: "c1", addressId: "a1" });
    expect(init.params.header["If-Match"]).toBe('"2"');
    expect(init.body.address.line1).toBe("14 Mirpur Road");
    expect(success).toHaveBeenCalledWith("Address saved");
  });

  it("shows stale banner on version conflict (412)", async () => {
    PUT.mockResolvedValue(reply(412, { code: "COMMON.VERSION_CONFLICT" }));
    wrap(<AddressForm organizationId="o1" customerId="c1" initial={sampleAddress} onDone={vi.fn()} />);

    fireEvent.change(screen.getByLabelText(/^Line 1/), { target: { value: "14 Mirpur Road" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(await screen.findByRole("button", { name: "Close and show the latest" })).toBeTruthy();
    expect(screen.getByLabelText(/^Line 1/)).toHaveValue("14 Mirpur Road");
  });
});

describe("CustomerAddresses", () => {
  afterEach(() => {
    cleanup();
    DELETE.mockReset();
    success.mockReset();
  });

  it("renders empty state when no addresses exist", () => {
    wrap(<CustomerAddresses organizationId="o1" customerId="c1" addresses={[]} canManage archived={false} />);
    expect(screen.getByText("No addresses recorded for this customer.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Add address" })).toBeTruthy();
  });

  it("renders address items with badges and details", () => {
    wrap(
      <CustomerAddresses
        organizationId="o1"
        customerId="c1"
        addresses={[sampleAddress]}
        canManage
        archived={false}
      />,
    );
    expect(screen.getByText("Billing")).toBeTruthy();
    expect(screen.getByText("Default")).toBeTruthy();
    expect(screen.getByText("12 Mirpur Road")).toBeTruthy();
    expect(screen.getByText("Flat 4B")).toBeTruthy();
    expect(screen.getByText("Dhaka, Dhaka, 1205, BD")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Edit address" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Delete address" })).toBeTruthy();
  });

  it("hides management actions when canManage is false or archived", () => {
    wrap(
      <CustomerAddresses
        organizationId="o1"
        customerId="c1"
        addresses={[sampleAddress]}
        canManage={false}
        archived={false}
      />,
    );
    expect(screen.queryByRole("button", { name: "Add address" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Edit address" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Delete address" })).toBeNull();
  });

  it("deleting address triggers confirm dialog and DELETE call", async () => {
    DELETE.mockResolvedValue(reply(204, {}));
    wrap(
      <CustomerAddresses
        organizationId="o1"
        customerId="c1"
        addresses={[sampleAddress]}
        canManage
        archived={false}
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "Delete address" }));
    expect(await screen.findByText("Delete address?")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Delete address" }));
    await waitFor(() => expect(DELETE).toHaveBeenCalled());
    const [path, init] = DELETE.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/addresses/{addressId}");
    expect(init.params.path).toEqual({ customerId: "c1", addressId: "a1" });
    expect(success).toHaveBeenCalledWith("Address deleted");
  });
});

describe("ContactForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    PUT.mockReset();
    DELETE.mockReset();
    success.mockReset();
  });

  it("creates a contact with normalized phone and Idempotency-Key", async () => {
    POST.mockResolvedValue(reply(201, { id: "ct2", name: "Karim" }));
    const onDone = vi.fn();
    wrap(<ContactForm organizationId="o1" customerId="c1" onDone={onDone} />);

    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Karim Mia" } });
    fireEvent.change(screen.getByLabelText(/^Designation/), { target: { value: "Sales Rep" } });
    fireEvent.change(screen.getByLabelText(/^Phone/), { target: { value: "01711-222 333" } });
    fireEvent.change(screen.getByLabelText(/^Email/), { target: { value: "karim@example.com" } });
    fireEvent.click(screen.getByLabelText(/^Primary contact/));

    fireEvent.click(screen.getByRole("button", { name: "Add contact" }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/contacts");
    expect(init.params.path).toEqual({ customerId: "c1" });
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({
      name: "Karim Mia",
      designation: "Sales Rep",
      phone: "01711222333",
      email: "karim@example.com",
      primary: true,
    });
    expect(success).toHaveBeenCalledWith("Contact added");
  });

  it("edits a contact and sends If-Match header", async () => {
    PUT.mockResolvedValue(reply(200, { id: "ct1", version: 4 }));
    const onDone = vi.fn();
    wrap(<ContactForm organizationId="o1" customerId="c1" initial={sampleContact} onDone={onDone} />);

    expect(screen.getByLabelText(/^Name/)).toHaveValue("Rahim Uddin");
    fireEvent.change(screen.getByLabelText(/^Designation/), { target: { value: "CEO" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/contacts/{contactId}");
    expect(init.params.path).toEqual({ customerId: "c1", contactId: "ct1" });
    expect(init.params.header["If-Match"]).toBe('"3"');
    expect(init.body.designation).toBe("CEO");
    expect(success).toHaveBeenCalledWith("Contact saved");
  });

  it("shows stale banner on version conflict (412)", async () => {
    PUT.mockResolvedValue(reply(412, { code: "COMMON.VERSION_CONFLICT" }));
    wrap(<ContactForm organizationId="o1" customerId="c1" initial={sampleContact} onDone={vi.fn()} />);

    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Rahim Edited" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(await screen.findByRole("button", { name: "Close and show the latest" })).toBeTruthy();
  });
});

describe("CustomerContacts", () => {
  afterEach(() => {
    cleanup();
    DELETE.mockReset();
    success.mockReset();
  });

  it("renders empty state when no contacts exist", () => {
    wrap(<CustomerContacts organizationId="o1" customerId="c1" contacts={[]} canManage archived={false} />);
    expect(screen.getByText("No contacts recorded for this customer.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Add contact" })).toBeTruthy();
  });

  it("renders contact items with primary badge, phone and email links", () => {
    wrap(
      <CustomerContacts
        organizationId="o1"
        customerId="c1"
        contacts={[sampleContact]}
        canManage
        archived={false}
      />,
    );
    expect(screen.getByText("Rahim Uddin")).toBeTruthy();
    expect(screen.getByText("Primary")).toBeTruthy();
    expect(screen.getByText("(Operations Manager)")).toBeTruthy();
    expect(screen.getByRole("link", { name: /01711000000/ })).toHaveAttribute("href", "tel:01711000000");
    expect(screen.getByRole("link", { name: /rahim@example.com/ })).toHaveAttribute(
      "href",
      "mailto:rahim@example.com",
    );
    expect(screen.getByRole("button", { name: "Edit contact" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Delete contact" })).toBeTruthy();
  });

  it("hides management actions when canManage is false or archived", () => {
    wrap(
      <CustomerContacts
        organizationId="o1"
        customerId="c1"
        contacts={[sampleContact]}
        canManage={false}
        archived={false}
      />,
    );
    expect(screen.queryByRole("button", { name: "Add contact" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Edit contact" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Delete contact" })).toBeNull();
  });

  it("deleting contact triggers confirm dialog and DELETE call", async () => {
    DELETE.mockResolvedValue(reply(204, {}));
    wrap(
      <CustomerContacts
        organizationId="o1"
        customerId="c1"
        contacts={[sampleContact]}
        canManage
        archived={false}
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "Delete contact" }));
    expect(await screen.findByText("Delete contact?")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Delete contact" }));
    await waitFor(() => expect(DELETE).toHaveBeenCalled());
    const [path, init] = DELETE.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/contacts/{contactId}");
    expect(init.params.path).toEqual({ customerId: "c1", contactId: "ct1" });
    expect(success).toHaveBeenCalledWith("Contact deleted");
  });
});

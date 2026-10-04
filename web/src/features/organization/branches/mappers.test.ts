import { describe, expect, it } from "vitest";
import { formatAddress, toBranchRow, type BranchView } from "./mappers";

describe("branches", () => {
  it("joins the address parts that exist", () => {
    expect(formatAddress({ line1: "12 Mirpur Road", city: "Dhaka", line2: " ", district: null })).toBe(
      "12 Mirpur Road, Dhaka",
    );
    expect(formatAddress({})).toBeNull();
    expect(formatAddress(null)).toBeNull();
  });

  it("keeps the version for the edit", () => {
    const view = {
      id: "b1",
      organizationId: "o1",
      code: "DHK",
      name: "Dhaka",
      address: { city: "Dhaka" },
      phone: null,
      email: null,
      status: "ACTIVE",
      version: 3,
    } as BranchView;
    expect(toBranchRow(view)).toMatchObject({ code: "DHK", place: "Dhaka", version: 3 });
  });
});

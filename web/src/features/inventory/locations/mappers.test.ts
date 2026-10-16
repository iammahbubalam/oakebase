import { describe, expect, it } from "vitest";
import { sortStockLocations, toStockLocation, type LocationOptionView } from "./mappers";

const view = (over: Partial<LocationOptionView>): LocationOptionView => ({
  id: "1",
  code: "GUL",
  name: "Gulshan shop",
  typeCode: "STORE",
  address: {} as never,
  phone: null,
  email: null,
  ...over,
});

describe("stock locations", () => {
  it("read as 'Name (CODE)' and keep the type's word for display", () => {
    expect(toStockLocation(view({}))).toEqual({
      id: "1",
      code: "GUL",
      name: "Gulshan shop",
      label: "Gulshan shop (GUL)",
      typeCode: "STORE",
    });
  });

  it("are listed by name", () => {
    const places = [
      toStockLocation(view({ id: "b", name: "Uttara" })),
      toStockLocation(view({ id: "a", name: "Airport" })),
    ];
    expect(sortStockLocations(places).map((p) => p.id)).toEqual(["a", "b"]);
  });
});

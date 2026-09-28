import { describe, expect, it } from "vitest";
import { productsKeys } from "./keys";

describe("productsKeys", () => {
  it("start with the organization and carry the search", () => {
    expect(productsKeys.list("o1", { q: "milk" })).toEqual([
      "org",
      "o1",
      "catalog",
      "products",
      "list",
      { q: "milk" },
    ]);
  });

  it("make the same key for no search and an empty one", () => {
    expect(productsKeys.list("o1")).toEqual(productsKeys.list("o1", { q: undefined }));
  });

  it("differ between organizations", () => {
    expect(productsKeys.list("o1")).not.toEqual(productsKeys.list("o2"));
  });
});

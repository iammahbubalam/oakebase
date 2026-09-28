import { describe, expect, it } from "vitest";
import { toCategoryRow, type CategoryView } from "./mappers";

const view: CategoryView = {
  id: "c1",
  organizationId: "o1",
  code: "DAIRY",
  name: "Dairy",
  description: null,
  status: "ARCHIVED",
  version: 4,
};

describe("toCategoryRow", () => {
  it("keeps what the list shows and the version for the edit", () => {
    expect(toCategoryRow(view)).toEqual({
      id: "c1",
      code: "DAIRY",
      name: "Dairy",
      description: null,
      status: "ARCHIVED",
      version: 4,
    });
  });
});

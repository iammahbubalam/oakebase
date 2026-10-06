import { describe, expect, it } from "vitest";
import { toCategoryRow, type CategoryView } from "./mappers";

// A backend payload as the API returns it. Fill in the fields the mapper reads.
const view = { id: "0192a000-0000-7000-8000-000000000001" } as CategoryView;

describe("toCategoryRow", () => {
  it("keeps the id", () => {
    expect(toCategoryRow(view).id).toBe(view.id);
  });
});

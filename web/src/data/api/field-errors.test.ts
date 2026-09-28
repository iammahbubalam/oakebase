import { describe, expect, it, vi } from "vitest";
import { applyBackendFieldErrors, toFormPath } from "./field-errors";

describe("toFormPath", () => {
  it("turns indexed backend paths into form paths", () => {
    expect(toFormPath("code")).toBe("code");
    expect(toFormPath("lines[0].quantity")).toBe("lines.0.quantity");
    expect(toFormPath("lines[12].batches[3].id")).toBe("lines.12.batches.3.id");
  });
});

describe("applyBackendFieldErrors", () => {
  it("puts each error under its field, the first one per field, focusing the first", () => {
    const setError = vi.fn();
    const leftover = applyBackendFieldErrors(
      setError as never,
      [
        { field: "code", issue: "must not be blank" },
        { field: "code", issue: "second message ignored" },
        { field: "lines[0].quantity", issue: "must be greater than 0" },
      ],
      ["code", "name", "lines"],
    );
    expect(setError.mock.calls).toEqual([
      ["code", { type: "server", message: "Must not be blank." }, { shouldFocus: true }],
      ["lines.0.quantity", { type: "server", message: "Must be greater than 0." }, { shouldFocus: false }],
    ]);
    expect(leftover).toEqual([]);
  });

  it("returns what has no field on this form for the form-level area", () => {
    const setError = vi.fn();
    const leftover = applyBackendFieldErrors(
      setError as never,
      [{ field: "organizationId", issue: "must not be null" }, { issue: "request body is malformed" }],
      ["code", "name"],
    );
    expect(setError).not.toHaveBeenCalled();
    expect(leftover).toEqual(["organizationId: must not be null", "request body is malformed"]);
  });
});

import { act, renderHook } from "@testing-library/react";
import { useForm } from "react-hook-form";
import { describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { useSubmitForm } from "./use-submit-form";

type V = { code: string; name: string };

function setup(submit: (v: V) => Promise<unknown>, onSuccess = vi.fn()) {
  return renderHook(() => {
    const form = useForm<V>({ defaultValues: { code: "DAIRY", name: "Dairy" } });
    const state = useSubmitForm({
      form,
      submit,
      fields: ["code", "name"],
      errorFields: { "X.CODE_TAKEN": { field: "code", message: "Code taken." } },
      onSuccess,
    });
    return { form, state };
  });
}

describe("useSubmitForm", () => {
  it("saves and reports success", async () => {
    const onSuccess = vi.fn();
    const { result } = setup(async () => ({ id: "c1" }), onSuccess);
    await act(() => result.current.state.onSubmit());
    expect(onSuccess).toHaveBeenCalledWith({ id: "c1" });
    expect(result.current.state.formError).toBeNull();
  });

  it("a second submit while the first is running is ignored; after it finishes, submitting works again", async () => {
    let finish!: (value: unknown) => void;
    const submit = vi.fn(() => new Promise((resolve) => (finish = resolve)));
    const { result } = setup(submit);
    let first!: Promise<void>;
    let second!: Promise<void>;
    await act(async () => {
      first = result.current.state.onSubmit();
      second = result.current.state.onSubmit();
      await Promise.resolve();
    });
    expect(submit).toHaveBeenCalledTimes(1);
    await act(async () => {
      finish({ id: "c1" });
      await Promise.all([first, second]);
    });
    submit.mockResolvedValue({ id: "c2" });
    await act(() => result.current.state.onSubmit());
    expect(submit).toHaveBeenCalledTimes(2);
  });

  it("a failed save releases the guard, so the user can try again", async () => {
    const submit = vi
      .fn()
      .mockRejectedValueOnce(new ApiError(500, { code: "COMMON.UNEXPECTED" }))
      .mockResolvedValueOnce({ id: "c1" });
    const { result } = setup(submit);
    await act(() => result.current.state.onSubmit());
    await act(() => result.current.state.onSubmit());
    expect(submit).toHaveBeenCalledTimes(2);
  });

  it("412 → stale, input kept", async () => {
    const { result } = setup(async () =>
      Promise.reject(new ApiError(412, { code: "COMMON.VERSION_CONFLICT" })),
    );
    await act(() => result.current.state.onSubmit());
    expect(result.current.state.stale).toBe(true);
    expect(result.current.form.getValues("name")).toBe("Dairy");
  });

  it("a known business code lands on its field", async () => {
    const { result } = setup(async () => Promise.reject(new ApiError(409, { code: "X.CODE_TAKEN" })));
    await act(() => result.current.state.onSubmit());
    expect(result.current.form.getFieldState("code").error?.message).toBe("Code taken.");
    expect(result.current.state.formError).toBeNull();
  });

  it("field details land on fields; unknown fields become messages and a form error", async () => {
    const { result } = setup(async () =>
      Promise.reject(
        new ApiError(400, {
          code: "COMMON.VALIDATION_FAILED",
          details: [
            { field: "name", issue: "must not be blank" },
            { field: "organizationId", issue: "must not be null" },
          ],
        }),
      ),
    );
    await act(() => result.current.state.onSubmit());
    expect(result.current.form.getFieldState("name").error?.message).toBe("Must not be blank.");
    expect(result.current.state.messages).toEqual(["organizationId: must not be null"]);
    expect(result.current.state.formError).toMatchObject({ category: "validation" });
  });

  it("anything else is a form-level error, and a new submit clears the old outcome", async () => {
    let fail = true;
    const { result } = setup(async () => {
      if (fail) throw ApiError.network(new TypeError("x"));
      return {};
    });
    await act(() => result.current.state.onSubmit());
    expect(result.current.state.formError).toMatchObject({ category: "network" });
    fail = false;
    await act(() => result.current.state.onSubmit());
    expect(result.current.state.formError).toBeNull();
  });
});

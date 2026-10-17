import { act, renderHook } from "@testing-library/react";
import { useForm } from "react-hook-form";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { nowLocalInput } from "@/domain/datetime";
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

describe("useSubmitForm — a date that defaults to 'now' is taken when Save is pressed (audit M-5)", () => {
  type D = { occurredAt: string; memo: string };

  function setupDated(submit: (v: D) => Promise<unknown>) {
    return renderHook(() => {
      const form = useForm<D>({ defaultValues: { occurredAt: nowLocalInput("Asia/Dhaka"), memo: "" } });
      const state = useSubmitForm({
        form,
        submit,
        fields: ["occurredAt", "memo"],
        stampNow: { fields: ["occurredAt"], timeZone: "Asia/Dhaka" },
      });
      return { form, state };
    });
  }

  afterEach(() => vi.useRealTimers());

  it("a screen opened at 09:00 and saved at 12:30 records 12:30", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-10-17T03:00:00Z")); // 09:00 in Dhaka
    const submit = vi.fn(async () => ({ id: "x" }));
    const { result } = setupDated(submit);
    expect(result.current.form.getValues("occurredAt")).toBe("2026-10-17T09:00");
    vi.setSystemTime(new Date("2026-10-17T06:30:00Z")); // 12:30
    await act(() => result.current.state.onSubmit());
    expect(submit).toHaveBeenCalledWith({ occurredAt: "2026-10-17T12:30", memo: "" });
  });

  it("a date the person typed is theirs and is never replaced", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-10-17T03:00:00Z"));
    const submit = vi.fn(async () => ({ id: "x" }));
    const { result } = setupDated(submit);
    act(() => result.current.form.setValue("occurredAt", "2026-10-15T10:00"));
    vi.setSystemTime(new Date("2026-10-17T06:30:00Z"));
    await act(() => result.current.state.onSubmit());
    expect(submit).toHaveBeenCalledWith({ occurredAt: "2026-10-15T10:00", memo: "" });
  });

  it("pressing Save again after a failure sends the same moment (same Idempotency-Key, same body)", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-10-17T03:00:00Z"));
    const submit = vi
      .fn<(v: D) => Promise<unknown>>()
      .mockRejectedValueOnce(ApiError.network(new TypeError("fetch failed")))
      .mockResolvedValue({ id: "x" });
    const { result } = setupDated(submit);
    vi.setSystemTime(new Date("2026-10-17T06:30:00Z"));
    await act(() => result.current.state.onSubmit());
    vi.setSystemTime(new Date("2026-10-17T06:45:00Z")); // fifteen minutes later
    await act(() => result.current.state.onSubmit());
    expect(submit.mock.calls.map((c) => c[0].occurredAt)).toEqual(["2026-10-17T12:30", "2026-10-17T12:30"]);
  });

  it("after a save that keeps the form open (reset for the next entry), the next save is stamped again", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-10-17T03:00:00Z"));
    const submit = vi.fn<(v: D) => Promise<unknown>>(async () => ({ id: "x" }));
    const { result } = setupDated(submit);
    vi.setSystemTime(new Date("2026-10-17T04:00:00Z"));
    await act(() => result.current.state.onSubmit());
    act(() => result.current.form.reset({ occurredAt: nowLocalInput("Asia/Dhaka"), memo: "" })); // 10:00 now
    vi.setSystemTime(new Date("2026-10-17T05:00:00Z"));
    await act(() => result.current.state.onSubmit());
    expect(submit.mock.calls.map((c) => c[0].occurredAt)).toEqual(["2026-10-17T10:00", "2026-10-17T11:00"]);
  });
});

describe("useSubmitForm — a rule with no message of its own says what the server said", () => {
  it("the server's sentence lands at the field (a weak password names the rule it broke)", async () => {
    const submit = vi.fn(async () => {
      throw new ApiError(422, {
        code: "IDENTITY.PASSWORD_TOO_WEAK",
        message: "That password is on the list of commonly used passwords.",
      });
    });
    const { result } = renderHook(() => {
      const form = useForm<{ password: string }>({ defaultValues: { password: "Password123!" } });
      const state = useSubmitForm({
        form,
        submit,
        fields: ["password"],
        errorFields: { "IDENTITY.PASSWORD_TOO_WEAK": { field: "password" } },
      });
      return { form, state };
    });
    await act(() => result.current.state.onSubmit());
    expect(result.current.form.getFieldState("password").error?.message).toBe(
      "That password is on the list of commonly used passwords.",
    );
    expect(result.current.state.formError).toBeNull();
  });
});

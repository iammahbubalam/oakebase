import { QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { makeQueryClient } from "./client";
import { orgKey } from "./keys";
import { ALREADY_DONE_NOTICE, ifMatch, STALE_ACCESS_NOTICE, useApiMutation } from "./mutation";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));
const message = vi.hoisted(() => vi.fn());
vi.mock("sonner", () => ({ toast: { message } }));

function setup<T>(
  call: (v: T, ctx: { idempotencyKey: string }) => Promise<unknown>,
  extra: { refresh?: boolean; alreadyDone?: readonly string[]; refreshOnError?: boolean } = {},
) {
  const client = makeQueryClient();
  const invalidate = vi.spyOn(client, "invalidateQueries");
  const hook = renderHook(
    () => useApiMutation({ call, invalidates: () => [orgKey("o1", "sales", "orders")], ...extra }),
    { wrapper: ({ children }) => <QueryClientProvider client={client}>{children}</QueryClientProvider> },
  );
  return { ...hook, invalidate };
}

describe("useApiMutation", () => {
  afterEach(() => {
    cleanup();
    refresh.mockReset();
    message.mockReset();
  });

  it("sends the same Idempotency-Key when Save is pressed again after a failure", async () => {
    const keys: string[] = [];
    const call = vi.fn(async (_v: unknown, ctx: { idempotencyKey: string }) => {
      keys.push(ctx.idempotencyKey);
      if (keys.length === 1) throw ApiError.network(new TypeError("fetch failed"));
      return { id: "so-1" };
    });
    const { result } = setup(call);

    await act(() => result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(result.current.error?.category).toBe("network"));
    await act(() => result.current.mutateAsync({}));

    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
    expect(call).toHaveBeenCalledTimes(2); // never retried on its own
  });

  it("two presses at the same moment carry the same Idempotency-Key, so the backend makes one document", async () => {
    const keys: string[] = [];
    const call = vi.fn(async (_v: unknown, ctx: { idempotencyKey: string }) => {
      keys.push(ctx.idempotencyKey);
      return { id: "so-1" };
    });
    const { result } = setup(call);
    await act(async () => {
      await Promise.all([result.current.mutateAsync({}), result.current.mutateAsync({})]);
    });
    expect(keys).toHaveLength(2); // the mutation layer does not drop a press (the form guard does)...
    expect(keys[0]).toBe(keys[1]); // ...but both are the same intent, which is what makes the retry safe
  });

  it("starts a new intent after success, and a new form (mount) gets a new key", async () => {
    const keys: string[] = [];
    const call = async (_v: unknown, ctx: { idempotencyKey: string }) => {
      keys.push(ctx.idempotencyKey);
      return {};
    };
    const first = setup(call);
    await act(() => first.result.current.mutateAsync({}));
    await act(() => first.result.current.mutateAsync({}));
    first.unmount();
    const second = setup(call);
    await act(() => second.result.current.mutateAsync({}));
    expect(new Set(keys).size).toBe(3);
  });

  it("invalidates exactly the declared keys and refreshes the page when asked", async () => {
    const { result, invalidate } = setup(async () => ({}), { refresh: true });
    await act(() => result.current.mutateAsync({}));
    expect(invalidate).toHaveBeenCalledTimes(1);
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ["org", "o1", "sales", "orders"] });
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("a 412 comes back as a stale error and keeps the intent (the form keeps its values)", async () => {
    const call = vi.fn(async () => {
      throw new ApiError(412, { code: "COMMON.VERSION_CONFLICT" });
    });
    const { result, invalidate } = setup(call);
    const keyBefore = result.current.intentKey;
    await act(() => result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(result.current.error?.category).toBe("stale"));
    expect(result.current.intentKey).toBe(keyBefore);
    expect(invalidate).not.toHaveBeenCalled();
  });

  it("an idempotency conflict moves to a new key, so the user is not stuck with 'try again' forever", async () => {
    const keys: string[] = [];
    const call = vi.fn(async (_v: unknown, ctx: { idempotencyKey: string }) => {
      keys.push(ctx.idempotencyKey);
      if (keys.length === 1) throw new ApiError(409, { code: "COMMON.IDEMPOTENCY_KEY_CONFLICT" });
      return {};
    });
    const { result } = setup(call);
    await act(() => result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(result.current.error?.category).toBe("idempotency_conflict"));
    await act(() => result.current.mutateAsync({}));
    expect(keys[1]).not.toBe(keys[0]);
  });

  it.each([
    [403, "COMMON.FORBIDDEN"],
    [404, "SALES.SALES_ORDER_NOT_FOUND"],
  ])(
    "a %i on a write the page offered: one calm notice, the page redrawn once, never retried",
    async (status, code) => {
      const call = vi.fn(async () => {
        throw new ApiError(status, { code });
      });
      const { result } = setup(call);
      await act(() => result.current.mutateAsync({}).catch(() => undefined));
      await waitFor(() => expect(result.current.isError).toBe(true));
      expect(message).toHaveBeenCalledExactlyOnceWith(STALE_ACCESS_NOTICE);
      expect(refresh).toHaveBeenCalledTimes(1);
      expect(call).toHaveBeenCalledTimes(1);
    },
  );

  it.each([
    [403, "IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS"],
    [409, "SALES.CREDIT_LIMIT_EXCEEDED"],
    [422, "ACCOUNTING.PERIOD_CLOSED"],
    [412, "COMMON.VERSION_CONFLICT"],
  ])("a %i %s is an answer, not a stale screen: no notice, no redraw", async (status, code) => {
    const { result } = setup(async () => {
      throw new ApiError(status, { code });
    });
    await act(() => result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(message).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("a code listed as 'already done' means someone else got there first: one notice, one redraw, no retry", async () => {
    const call = vi.fn(async () => {
      throw new ApiError(409, { code: "INVENTORY.TRANSFER_NOT_REQUESTED" });
    });
    const { result } = setup(call, { alreadyDone: ["INVENTORY.TRANSFER_NOT_REQUESTED"] });
    await act(() => result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(message).toHaveBeenCalledExactlyOnceWith(ALREADY_DONE_NOTICE);
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(call).toHaveBeenCalledTimes(1);
  });

  it("any other conflict, and a listed code on a mutation that did not list it, redraw nothing", async () => {
    const { result } = setup(
      async () => {
        throw new ApiError(409, { code: "INVENTORY.INSUFFICIENT_STOCK" });
      },
      { alreadyDone: ["INVENTORY.TRANSFER_NOT_REQUESTED"] },
    );
    await act(() => result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(message).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("a write made of several calls can redraw on failure too (what went through before it is real); a plain write does not", async () => {
    const fail = async () => {
      throw new ApiError(500, { code: "COMMON.UNEXPECTED" });
    };
    const several = setup(fail, { refreshOnError: true });
    await act(() => several.result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(several.result.current.isError).toBe(true));
    expect(refresh).toHaveBeenCalledTimes(1);

    refresh.mockReset();
    const plain = setup(fail);
    await act(() => plain.result.current.mutateAsync({}).catch(() => undefined));
    await waitFor(() => expect(plain.result.current.isError).toBe(true));
    expect(refresh).not.toHaveBeenCalled();
  });

  it("formats If-Match as the backend's quoted version", () => {
    expect(ifMatch(3)).toBe('"3"');
  });
});

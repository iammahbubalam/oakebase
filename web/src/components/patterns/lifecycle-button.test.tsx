import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { LifecycleButton } from "./lifecycle-button.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));
const toast = { success: vi.fn(), info: vi.fn(), error: vi.fn() };
vi.mock("sonner", () => ({
  toast: {
    success: (m: string) => toast.success(m),
    info: (m: string) => toast.info(m),
    error: (m: string) => toast.error(m),
  },
}));

function renderButton(
  archived: boolean,
  onArchive = vi.fn(async () => ({})),
  onActivate = vi.fn(async () => ({})),
) {
  render(
    <LifecycleButton
      label="DAIRY"
      noun="category"
      archived={archived}
      consequence={<p>It can no longer be chosen.</p>}
      onArchive={onArchive}
      onActivate={onActivate}
    />,
  );
  return { onArchive, onActivate };
}

describe("LifecycleButton", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("archives only after the confirmation, which names the record and the consequence", async () => {
    const { onArchive } = renderButton(false);
    fireEvent.click(screen.getByRole("button", { name: "Archive" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(dialog.textContent).toContain("Archive DAIRY?");
    expect(dialog.textContent).toContain("It can no longer be chosen.");
    expect(onArchive).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Archive category" }));
    await waitFor(() => expect(toast.success).toHaveBeenCalledWith("DAIRY archived"));
  });

  it("activates directly — it is harmless", async () => {
    const { onActivate } = renderButton(true);
    fireEvent.click(screen.getByRole("button", { name: "Activate" }));
    await waitFor(() => expect(onActivate).toHaveBeenCalledTimes(1));
    expect(toast.success).toHaveBeenCalledWith("DAIRY is active again");
  });

  it("'already active' from another tab refreshes and says so, it is not an error", async () => {
    renderButton(
      true,
      undefined,
      vi.fn(async () => Promise.reject(new ApiError(409, { code: "COMMON.ALREADY_ACTIVE" }))),
    );
    fireEvent.click(screen.getByRole("button", { name: "Activate" }));
    await waitFor(() => expect(toast.info).toHaveBeenCalledWith("It was already active."));
    expect(refresh).toHaveBeenCalled();
    expect(toast.error).not.toHaveBeenCalled();
  });

  it("a real failure is shown", async () => {
    renderButton(
      true,
      undefined,
      vi.fn(async () => Promise.reject(ApiError.network(new TypeError("x")))),
    );
    fireEvent.click(screen.getByRole("button", { name: "Activate" }));
    await waitFor(() => expect(toast.error).toHaveBeenCalledWith("Can't reach the server."));
  });
});

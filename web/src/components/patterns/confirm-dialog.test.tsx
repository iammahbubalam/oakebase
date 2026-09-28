import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { Button } from "@/components/ui/button";
import { ApiError } from "@/data/api/errors";
import { ConfirmDialog } from "./confirm-dialog.client";

function renderDialog(onConfirm: () => Promise<unknown>) {
  render(
    <ConfirmDialog
      trigger={<Button>Archive</Button>}
      title="Archive MILK?"
      confirmLabel="Archive product"
      destructive
      onConfirm={onConfirm}
    >
      <p>It will no longer be offered on new orders.</p>
    </ConfirmDialog>,
  );
  fireEvent.click(screen.getByRole("button", { name: "Archive" }));
}

describe("ConfirmDialog", () => {
  afterEach(cleanup);

  it("states the consequence, focuses Cancel for a destructive command", async () => {
    renderDialog(async () => undefined);
    const dialog = await screen.findByRole("alertdialog");
    expect(dialog.textContent).toContain("no longer be offered");
    await waitFor(() => expect(screen.getByRole("button", { name: "Cancel" })).toHaveFocus());
  });

  it("Escape closes it without running the command", async () => {
    const onConfirm = vi.fn(async () => undefined);
    renderDialog(onConfirm);
    const dialog = await screen.findByRole("alertdialog");
    fireEvent.keyDown(dialog, { key: "Escape" });
    await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it("disables both buttons while the command runs, closes when it succeeds", async () => {
    let finish: () => void = () => undefined;
    renderDialog(() => new Promise<void>((r) => (finish = r)));
    fireEvent.click(await screen.findByRole("button", { name: "Archive product" }));
    await waitFor(() => expect(screen.getByRole("button", { name: /Archive product/ })).toBeDisabled());
    expect(screen.getByRole("button", { name: "Cancel" })).toBeDisabled();
    finish();
    await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
  });

  it("keeps the dialog open with the error when the command fails", async () => {
    renderDialog(async () => {
      throw new ApiError(500, { code: "COMMON.UNEXPECTED", correlationId: "c-9" }).toSnapshot();
    });
    fireEvent.click(await screen.findByRole("button", { name: "Archive product" }));
    expect(await screen.findByText("c-9")).toBeTruthy();
    expect(screen.getByRole("alertdialog")).toBeTruthy();
  });
});

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PageHeader } from "./page-header";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("PageHeader printable", () => {
  it("a document page has a Print button that opens the print dialog; the button itself is not printed", () => {
    const print = vi.spyOn(window, "print").mockImplementation(() => undefined);
    render(<PageHeader title="Invoice INV-1" printable />);
    const button = screen.getByRole("button", { name: "Print" });
    expect(button.className).toContain("print:hidden");
    fireEvent.click(button);
    expect(print).toHaveBeenCalledTimes(1);
  });

  it("an ordinary page has no Print button, and the actions of a printable one are left out of the printout", () => {
    const { container, rerender } = render(<PageHeader title="Sales orders" />);
    expect(screen.queryByRole("button", { name: "Print" })).toBeNull();
    rerender(<PageHeader title="Invoice" printable actions={<button>Record receipt</button>} />);
    expect(container.querySelector(".print\\:hidden")?.textContent).toContain("Record receipt");
  });
});

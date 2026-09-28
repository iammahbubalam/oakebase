import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { StatusBadge } from "./status-badge";

describe("StatusBadge", () => {
  afterEach(cleanup);

  it("shows the label as text — colour is never the only signal", () => {
    render(<StatusBadge {...LIFECYCLE_STATUS.ARCHIVED} />);
    expect(screen.getByText("Archived")).toHaveClass("bg-status-neutral");
  });

  it("uses the tone's colours", () => {
    render(<StatusBadge {...LIFECYCLE_STATUS.ACTIVE} />);
    expect(screen.getByText("Active")).toHaveClass("bg-status-success", "text-status-success-foreground");
  });
});

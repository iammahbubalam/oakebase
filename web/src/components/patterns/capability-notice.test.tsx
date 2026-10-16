import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { CapabilityNotice } from "./capability-notice";

describe("CapabilityNotice", () => {
  afterEach(cleanup);
  it("is announced as a status and says what is missing and where to fix it", () => {
    render(
      <CapabilityNotice
        what="No place can sell yet."
        fix="A manager can switch on selling for a place in Locations."
      />,
    );
    expect(screen.getByRole("status").textContent).toContain("No place can sell yet.");
    expect(screen.getByRole("status").textContent).toContain("in Locations");
  });
});

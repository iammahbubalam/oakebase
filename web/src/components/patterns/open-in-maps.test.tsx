import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { OpenInMaps } from "./open-in-maps";

afterEach(cleanup);

describe("OpenInMaps", () => {
  it("is a link to the keyless Google Maps search, opened in a new tab without handing over the opener", () => {
    render(<OpenInMaps point={{ latitude: "23.780600", longitude: "90.415000" }} />);
    const link = screen.getByRole("link", { name: "Open in Maps" });
    expect(link.getAttribute("href")).toBe(
      "https://www.google.com/maps/search/?api=1&query=23.780600%2C90.415000",
    );
    expect(link.getAttribute("target")).toBe("_blank");
    expect(link.getAttribute("rel")).toBe("noopener noreferrer");
  });

  it("shows nothing when the place is not known (a person who may not read customers gets null)", () => {
    const { container } = render(<OpenInMaps point={null} />);
    expect(container.textContent).toBe("");
    cleanup();
    const again = render(<OpenInMaps point={undefined} />);
    expect(again.container.textContent).toBe("");
  });
});

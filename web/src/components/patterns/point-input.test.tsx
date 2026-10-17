import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PositionError } from "@/lib/geo/current-position";
import { EMPTY_POINT_DRAFT, type PointDraft } from "@/lib/geo/point-draft";
import { PointInput } from "./point-input.client";

const where = vi.hoisted(() => vi.fn());
vi.mock("@/lib/geo/current-position", async (importOriginal) => ({
  ...(await importOriginal<object>()),
  currentPosition: where,
}));
// The real map (Leaflet) is exercised in the browser tests; here it is a button that "clicks the map".
vi.mock("./map-point-picker.client", () => ({
  default: ({ onPick }: { onPick: (lat: string, lng: string) => void }) => (
    <button type="button" onClick={() => onPick("23.810300", "90.412500")}>
      click the map
    </button>
  ),
}));

let latest: PointDraft = EMPTY_POINT_DRAFT;
function Harness({
  initial = EMPTY_POINT_DRAFT,
  errors,
}: {
  initial?: PointDraft;
  errors?: { latitude?: string };
}) {
  const [draft, setDraft] = useState(initial);
  return (
    <PointInput
      value={draft}
      onChange={(next) => {
        latest = next;
        setDraft(next);
      }}
      errors={errors}
    />
  );
}
afterEach(() => {
  cleanup();
  where.mockReset();
  latest = EMPTY_POINT_DRAFT;
});

describe("PointInput", () => {
  it("typing a half records the place as typed and clears any phone accuracy", () => {
    render(<Harness initial={{ latitude: "1", longitude: "2", source: "DEVICE", accuracyMeters: "9.0" }} />);
    fireEvent.change(screen.getByLabelText("Latitude"), { target: { value: "23.5" } });
    expect(latest).toEqual({ latitude: "23.5", longitude: "2", source: "MANUAL", accuracyMeters: "" });
  });

  it("pasted coordinates fill both halves; a pasted Google Maps link says it came from a link", () => {
    render(<Harness />);
    const paste = screen.getByLabelText(/Paste coordinates or a map link/);
    fireEvent.change(paste, { target: { value: "23.7806, 90.4150" } });
    expect(latest).toEqual({
      latitude: "23.780600",
      longitude: "90.415000",
      source: "MANUAL",
      accuracyMeters: "",
    });
    fireEvent.change(paste, { target: { value: "https://www.google.com/maps/@23.81,90.41,17z" } });
    expect(latest).toMatchObject({ latitude: "23.810000", longitude: "90.410000", source: "LINK" });
  });

  it("text that is not a place is only complained about once the person leaves the box, and changes nothing", () => {
    render(<Harness />);
    const paste = screen.getByLabelText(/Paste coordinates or a map link/);
    fireEvent.change(paste, { target: { value: "Gulshan" } });
    expect(screen.queryByText(/Could not find coordinates/)).toBeNull();
    fireEvent.blur(paste);
    expect(screen.getByText(/Could not find coordinates/)).toBeTruthy();
    expect(latest).toEqual(EMPTY_POINT_DRAFT);
    fireEvent.change(paste, { target: { value: "https://maps.app.goo.gl/AbC" } });
    fireEvent.blur(paste);
    expect(screen.getByText(/short link cannot be read here/)).toBeTruthy();
  });

  it("'Use my current location' fills the place from the device, records DEVICE with its accuracy, and asks to check it", async () => {
    where.mockResolvedValue({ latitude: "23.780612", longitude: "90.400000", accuracyMeters: "8.3" });
    render(<Harness />);
    fireEvent.click(screen.getByRole("button", { name: "Use my current location" }));
    expect(await screen.findByText(/within about 8 m\. Check it, then save/)).toBeTruthy();
    expect(latest).toEqual({
      latitude: "23.780612",
      longitude: "90.400000",
      source: "DEVICE",
      accuracyMeters: "8.3",
    });
  });

  it("a device that cannot say where it is leaves the place empty — never 0, 0 — and tells the person what to do", async () => {
    where.mockRejectedValue(new PositionError("DENIED"));
    render(<Harness />);
    fireEvent.click(screen.getByRole("button", { name: "Use my current location" }));
    expect(await screen.findByText(/Location is switched off for this site/)).toBeTruthy();
    expect(latest).toEqual(EMPTY_POINT_DRAFT);
    // typing is still possible
    fireEvent.change(screen.getByLabelText("Latitude"), { target: { value: "23.5" } });
    expect(latest.latitude).toBe("23.5");
  });

  it("the map opens on request and a click on it records the place as picked", async () => {
    render(<Harness />);
    const toggle = screen.getByRole("button", { name: "Pick on a map" });
    expect(toggle.getAttribute("aria-expanded")).toBe("false");
    fireEvent.click(toggle);
    fireEvent.click(await screen.findByRole("button", { name: "click the map" }));
    expect(latest).toEqual({
      latitude: "23.810300",
      longitude: "90.412500",
      source: "MAP",
      accuracyMeters: "",
    });
    expect(screen.getByRole("button", { name: "Hide the map" }).getAttribute("aria-expanded")).toBe("true");
  });

  it("a half-filled or impossible place is said at its field; a good one offers a check in Maps", async () => {
    render(<Harness initial={{ latitude: "23.5", longitude: "", source: "MANUAL", accuracyMeters: "" }} />);
    expect(screen.getByText("Enter the longitude too.")).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Check in Maps" })).toBeNull();
    fireEvent.change(screen.getByLabelText("Longitude"), { target: { value: "90.4" } });
    await waitFor(() => expect(screen.getByRole("link", { name: "Check in Maps" })).toBeTruthy());
  });

  it("the server's words for a half win at that field, and the location can be removed", () => {
    render(
      <Harness
        initial={{ latitude: "23.5", longitude: "90.4", source: "MANUAL", accuracyMeters: "" }}
        errors={{ latitude: "Latitude must be between -90 and 90." }}
      />,
    );
    expect(screen.getByText("Latitude must be between -90 and 90.")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Remove the location" }));
    expect(latest).toEqual(EMPTY_POINT_DRAFT);
    expect(screen.queryByRole("button", { name: "Remove the location" })).toBeNull();
  });
});

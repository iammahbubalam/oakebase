import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { LocationOptions, soleChoiceId } from "./location-options";

describe("LocationOptions", () => {
  afterEach(cleanup);

  it("lists the places in the order given, sub-places indented", () => {
    render(
      <select aria-label="Place">
        <LocationOptions
          choices={[
            { id: "shop", label: "Gulshan shop (GUL)" },
            { id: "back", label: "Back room (BR)", depth: 1 },
          ]}
        />
      </select>,
    );
    const options = screen.getAllByRole("option") as HTMLOptionElement[];
    expect(options.map((o) => o.value)).toEqual(["shop", "back"]);
    expect(options[1]?.textContent?.startsWith(" ")).toBe(true);
    expect(options[0]?.disabled).toBe(false);
  });

  it("keeps a place that cannot do the thing, disabled, with the reason beside it", () => {
    render(
      <select aria-label="Place">
        <LocationOptions
          choices={[{ id: "wh", label: "Central warehouse (CEN)", disabledReason: "isn't set up to sell" }]}
        />
      </select>,
    );
    const option = screen.getByRole("option") as HTMLOptionElement;
    expect(option.disabled).toBe(true);
    expect(option.textContent).toBe("Central warehouse (CEN) — isn't set up to sell");
  });
});

describe("soleChoiceId", () => {
  it("pre-selects the only place that can be chosen", () => {
    expect(
      soleChoiceId([
        { id: "a", label: "A" },
        { id: "b", label: "B", disabledReason: "isn't set up" },
      ]),
    ).toBe("a");
  });

  it("pre-selects nothing when there are several, or none, to choose", () => {
    expect(
      soleChoiceId([
        { id: "a", label: "A" },
        { id: "b", label: "B" },
      ]),
    ).toBe("");
    expect(soleChoiceId([{ id: "a", label: "A", disabledReason: "no" }])).toBe("");
    expect(soleChoiceId([])).toBe("");
  });
});

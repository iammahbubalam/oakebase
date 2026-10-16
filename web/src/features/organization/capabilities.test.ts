import { describe, expect, it } from "vitest";
import { CAPABILITIES, capabilityLabel, capabilityOptions, isKnownCapability } from "./capabilities";

describe("capabilities", () => {
  it("name the three known ones in the business's words", () => {
    expect(CAPABILITIES.map((c) => c.label)).toEqual(["Holds stock", "Sells", "Receives goods"]);
    expect(capabilityLabel("SELL")).toBe("Sells");
  });

  it("an unknown code is shown readably, and kept among the switches so saving cannot drop it", () => {
    expect(capabilityLabel("MAKE_CHEESE")).toBe("Make cheese");
    expect(capabilityOptions(["SELL", "MAKE_CHEESE"]).map((o) => o.code)).toEqual([
      "HOLD_STOCK",
      "SELL",
      "RECEIVE",
      "MAKE_CHEESE",
    ]);
    expect(isKnownCapability("MAKE_CHEESE")).toBe(false);
    expect(isKnownCapability("RECEIVE")).toBe(true);
  });
});

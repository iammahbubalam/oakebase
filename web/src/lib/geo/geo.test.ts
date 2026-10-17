import { describe, expect, it } from "vitest";
import { googleMapsUrl } from "./maps-link";
import { parsePointText } from "./parse-point";

const ok = (text: string) => {
  const result = parsePointText(text);
  if (!result.ok) throw new Error(`expected a point from "${text}": ${result.problem}`);
  return result.point;
};
const problem = (text: string) => {
  const result = parsePointText(text);
  return result.ok ? "OK" : result.problem;
};

describe("parsePointText — coordinates", () => {
  it.each([
    ["23.7806, 90.4150"],
    ["23.7806,90.4150"],
    ["23.7806 90.4150"],
    ["  23.7806 ; 90.4150  "],
    ["23.7806° , 90.4150°"],
  ])("reads %j as a typed pair", (text) => {
    expect(ok(text)).toEqual({ latitude: "23.780600", longitude: "90.415000", source: "MANUAL" });
  });

  it("writes six decimals: a phone's long fraction is rounded, a short one padded", () => {
    expect(ok("23.78061234567, 90.4")).toMatchObject({ latitude: "23.780612", longitude: "90.400000" });
  });

  it("negative values are real places (the other hemispheres)", () => {
    expect(ok("-33.8688, 151.2093")).toMatchObject({ latitude: "-33.868800", longitude: "151.209300" });
    expect(ok("40.7128, -74.0060")).toMatchObject({ longitude: "-74.006000" });
  });
});

describe("parsePointText — a Google Maps link", () => {
  it.each([
    ["https://www.google.com/maps/@23.7806,90.4150,17z"],
    ["https://www.google.com/maps/place/Gulshan+Shop/@23.7806,90.4150,15z/data=!3m1!4b1"],
    ["https://www.google.com/maps?q=23.7806,90.4150"],
    ["https://www.google.com/maps/search/?api=1&query=23.7806%2C90.4150"],
    ["https://maps.google.com/?ll=23.7806,90.4150&z=15"],
    ["https://www.google.com/maps/place/X/data=!4m6!3d23.7806!4d90.4150"],
  ])("reads %j", (text) => {
    expect(ok(text)).toEqual({ latitude: "23.780600", longitude: "90.415000", source: "LINK" });
  });

  it("a short link has no coordinates in it and says what to do instead", () => {
    expect(problem("https://maps.app.goo.gl/AbCdEf123")).toBe("SHORT_LINK");
    expect(problem("goo.gl/maps/xyz")).toBe("SHORT_LINK");
  });
});

describe("parsePointText — what is refused, and why", () => {
  it("nothing typed", () => {
    expect(problem("")).toBe("EMPTY");
    expect(problem("   ")).toBe("EMPTY");
  });

  it("text that is not a place", () => {
    for (const text of ["Gulshan", "23.7806", "23.7806, ninety", "1,2,3", "https://example.com/page"]) {
      expect(problem(text), text).toBe("NOT_COORDINATES");
    }
  });

  it("out of range is refused, never wrapped or clamped", () => {
    expect(problem("91, 90")).toBe("OUT_OF_RANGE");
    expect(problem("23, 181")).toBe("OUT_OF_RANGE");
    expect(problem("-90.5, 10")).toBe("OUT_OF_RANGE");
    expect(ok("90, 180")).toMatchObject({ latitude: "90.000000", longitude: "180.000000" }); // the edges are valid
  });

  it("0, 0 is the sign of 'no location yet' and is never produced", () => {
    expect(problem("0, 0")).toBe("NULL_ISLAND");
    expect(problem("0.0000001, 0")).toBe("NULL_ISLAND"); // rounds to nothing
    expect(ok("0, 0.1")).toBeTruthy(); // one zero is fine
  });
});

describe("googleMapsUrl", () => {
  it("is the keyless search link, built from the server's own decimals", () => {
    expect(googleMapsUrl({ latitude: "23.780600", longitude: "90.415000" })).toBe(
      "https://www.google.com/maps/search/?api=1&query=23.780600%2C90.415000",
    );
  });
});

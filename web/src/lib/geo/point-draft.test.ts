import { describe, expect, it } from "vitest";
import {
  EMPTY_POINT_DRAFT,
  draftFromPoint,
  isEmptyDraft,
  pointDraftProblem,
  toPointRequest,
  type PointDraft,
} from "./point-draft";

const draft = (over: Partial<PointDraft> = {}): PointDraft => ({
  latitude: "23.780600",
  longitude: "90.415000",
  source: "MANUAL",
  accuracyMeters: "",
  ...over,
});

describe("pointDraftProblem", () => {
  it("an empty draft is no location, not an error", () => {
    expect(isEmptyDraft(EMPTY_POINT_DRAFT)).toBe(true);
    expect(pointDraftProblem(EMPTY_POINT_DRAFT)).toBeNull();
  });

  it("a good pair, with long fractions, passes", () => {
    expect(pointDraftProblem(draft())).toBeNull();
    expect(pointDraftProblem(draft({ latitude: "23.78061234567890", longitude: "-90.4" }))).toBeNull();
  });

  it("both halves are needed, and each is checked in words", () => {
    expect(pointDraftProblem(draft({ longitude: "" }))).toMatchObject({ field: "longitude" });
    expect(pointDraftProblem(draft({ latitude: "" }))).toMatchObject({ field: "latitude" });
    expect(pointDraftProblem(draft({ latitude: "91" }))).toMatchObject({ field: "latitude" });
    expect(pointDraftProblem(draft({ longitude: "181" }))).toMatchObject({ field: "longitude" });
    expect(pointDraftProblem(draft({ latitude: "abc" }))).toMatchObject({ field: "latitude" });
    expect(pointDraftProblem(draft({ latitude: "1e3" }))).toMatchObject({ field: "latitude" }); // an exponent is refused at the door
  });

  it("0, 0 is the sign of no location and is never sent", () => {
    expect(pointDraftProblem(draft({ latitude: "0", longitude: "0.0" }))?.message).toMatch(
      /not a real place/,
    );
    expect(pointDraftProblem(draft({ latitude: "0", longitude: "0.1" }))).toBeNull();
  });
});

describe("toPointRequest", () => {
  it("sends nothing for an empty draft", () => {
    expect(toPointRequest(EMPTY_POINT_DRAFT)).toBeUndefined();
  });

  it("keeps the source; the accuracy goes only with a phone's location", () => {
    expect(toPointRequest(draft({ source: "LINK", accuracyMeters: "12" }))).toEqual({
      latitude: "23.780600",
      longitude: "90.415000",
      source: "LINK",
      accuracyMeters: undefined,
    });
    expect(toPointRequest(draft({ source: "DEVICE", accuracyMeters: "12.5" }))?.accuracyMeters).toBe("12.5");
    expect(
      toPointRequest(draft({ source: "DEVICE", accuracyMeters: "far" }))?.accuracyMeters,
    ).toBeUndefined();
  });

  it("a location with no recorded source was typed", () => {
    expect(toPointRequest(draft({ source: "" }))?.source).toBe("MANUAL");
  });
});

describe("draftFromPoint", () => {
  it("starts a correction from what is saved, and an empty form from nothing", () => {
    expect(draftFromPoint(null)).toEqual(EMPTY_POINT_DRAFT);
    expect(
      draftFromPoint({
        latitude: "23.780600",
        longitude: "90.415000",
        source: "DEVICE",
        accuracyMeters: "8.0",
        setAt: "2026-10-17T10:00:00Z",
        setBy: null,
      }),
    ).toEqual({ latitude: "23.780600", longitude: "90.415000", source: "DEVICE", accuracyMeters: "8.0" });
  });
});

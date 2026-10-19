import { describe, expect, it } from "vitest";
import { toUserDetail, toUserRow, type UserView } from "./mappers";

const view: UserView = {
  id: "0192a000-0000-7000-8000-000000000001",
  username: "jdoe",
  displayName: "Jane Doe",
  status: "ACTIVE",
  lockedUntil: null,
  lastLoginAt: "2026-10-01T12:00:00Z",
  manageable: true,
};

describe("toUserRow", () => {
  it("keeps the id", () => {
    expect(toUserRow(view).id).toBe(view.id);
  });

  it("maps username", () => {
    expect(toUserRow(view).username).toBe("jdoe");
  });

  it("maps displayName", () => {
    expect(toUserRow(view).displayName).toBe("Jane Doe");
  });

  it("maps status", () => {
    expect(toUserRow(view).status).toBe("ACTIVE");
  });

  it("maps lockedUntil", () => {
    expect(toUserRow(view).lockedUntil).toBeNull();
  });

  it("maps lastLoginAt", () => {
    expect(toUserRow(view).lastLoginAt).toBe("2026-10-01T12:00:00Z");
  });

  it("maps manageable, true and false", () => {
    expect(toUserRow(view).manageable).toBe(true);
    expect(toUserRow({ ...view, manageable: false }).manageable).toBe(false);
  });
});

describe("toUserDetail", () => {
  it("returns the same shape as toUserRow", () => {
    expect(toUserDetail(view)).toEqual(toUserRow(view));
  });
});

import { describe, expect, it } from "vitest";
import {
  CHANGE_PASSWORD_ERROR_FIELDS,
  USER_ERROR_FIELDS,
  changePasswordSchema,
  createUserDefaults,
  createUserSchema,
  toChangePasswordRequest,
  toCreateUserRequest,
} from "./schemas";

const valid = { ...createUserDefaults(), username: "jdoe", displayName: "Jane Doe", password: "s3cret!!" };

const firstErrors = (v: typeof valid) => {
  const out: Record<string, string> = {};
  for (const i of createUserSchema.safeParse(v).error?.issues ?? []) out[i.path.join(".")] ??= i.message;
  return out;
};

describe("createUserSchema", () => {
  it("accepts valid input", () => {
    expect(createUserSchema.safeParse(valid).success).toBe(true);
  });

  it("rejects empty username", () => {
    expect(firstErrors({ ...valid, username: "" }).username).toBe("Enter at least 3 characters.");
  });

  it("rejects username under 3 chars", () => {
    expect(firstErrors({ ...valid, username: "ab" }).username).toBe("Enter at least 3 characters.");
  });

  it("rejects empty displayName", () => {
    expect(firstErrors({ ...valid, displayName: "" }).displayName).toBe("Enter a display name.");
  });

  it("rejects empty password", () => {
    expect(firstErrors({ ...valid, password: "" }).password).toBe("Enter at least 8 characters.");
  });

  it("rejects password under 8 chars", () => {
    expect(firstErrors({ ...valid, password: "1234567" }).password).toBe("Enter at least 8 characters.");
  });

  it("rejects username over 50 chars", () => {
    expect(firstErrors({ ...valid, username: "a".repeat(51) }).username).toBeDefined();
  });
});

describe("password bounds (core plan 33)", () => {
  it("eight characters pass; the server judges the rest (common passwords, the username, runs)", () => {
    expect(firstErrors({ ...valid, password: "12345678" }).password).toBeUndefined();
  });

  it("the ceiling is 72 bytes, not 72 characters: Bangla letters are three bytes each", () => {
    expect(firstErrors({ ...valid, password: "a".repeat(72) }).password).toBeUndefined();
    expect(firstErrors({ ...valid, password: "a".repeat(73) }).password).toMatch(/at most 72 bytes/);
    expect(firstErrors({ ...valid, password: "অ".repeat(24) }).password).toBeUndefined(); // 72 bytes
    expect(firstErrors({ ...valid, password: "অ".repeat(25) }).password).toMatch(/at most 72 bytes/); // 75 bytes, only 25 characters
  });

  it("a weak-password refusal is shown in the server's own words at the password field, in both forms", () => {
    expect(USER_ERROR_FIELDS["IDENTITY.PASSWORD_TOO_WEAK"]).toEqual({ field: "password" });
    expect(CHANGE_PASSWORD_ERROR_FIELDS["IDENTITY.PASSWORD_TOO_WEAK"]).toEqual({ field: "password" });
  });
});

describe("changePasswordSchema", () => {
  it("accepts valid input", () => {
    expect(changePasswordSchema.safeParse({ password: "newpass12" }).success).toBe(true);
  });

  it("rejects empty password", () => {
    const result = changePasswordSchema.safeParse({ password: "" });
    expect(result.success).toBe(false);
  });
});

describe("toCreateUserRequest", () => {
  it("trims username and displayName", () => {
    const body = toCreateUserRequest({
      username: "  jdoe  ",
      displayName: "  Jane Doe  ",
      password: "s3cret!!",
    });
    expect(body).toEqual({ username: "jdoe", displayName: "Jane Doe", password: "s3cret!!" });
  });
});

describe("toChangePasswordRequest", () => {
  it("passes password through", () => {
    expect(toChangePasswordRequest({ password: "newpass12" })).toEqual({ password: "newpass12" });
  });
});

describe("createUserDefaults", () => {
  it("returns blank values", () => {
    expect(createUserDefaults()).toEqual({ username: "", displayName: "", password: "" });
  });
});

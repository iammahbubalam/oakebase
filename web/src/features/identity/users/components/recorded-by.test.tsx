import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Grant, Session } from "@/domain/access";

const loadUserName = vi.hoisted(() => vi.fn());
vi.mock("../loaders", () => ({ loadUserName }));
vi.mock("server-only", () => ({}));

import { RecordedBy } from "./recorded-by";

const ORG = "org-1";
const session = (permissions: string[]): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin: false,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants: permissions.map((permission): Grant => ({ permission, scopeType: "ORGANIZATION", scopeId: ORG })),
  structure: null,
});
const show = async (props: Parameters<typeof RecordedBy>[0]) => render(await RecordedBy(props));

beforeEach(() => loadUserName.mockReset());

describe("RecordedBy", () => {
  it("names the person for someone who may read users", async () => {
    loadUserName.mockResolvedValue("Jane Doe");
    await show({ session: session(["IDENTITY.USER_READ"]), organizationId: ORG, userId: "u-9" });
    expect(screen.getByText("Jane Doe")).toBeTruthy();
    expect(loadUserName).toHaveBeenCalledWith(ORG, "u-9");
  });

  it("shows nothing — and asks nothing — for someone who may not read users: never a raw id", async () => {
    const { container } = await show({
      session: session(["SALES.READ"]),
      organizationId: ORG,
      userId: "u-9",
    });
    expect(container.textContent).toBe("");
    expect(loadUserName).not.toHaveBeenCalled();
  });

  it("a record the system wrote (no id) shows nothing", async () => {
    const { container } = await show({
      session: session(["IDENTITY.USER_READ"]),
      organizationId: ORG,
      userId: null,
    });
    expect(container.textContent).toBe("");
  });

  it("a person who cannot be found (the loader says so with null) shows nothing", async () => {
    loadUserName.mockResolvedValue(null);
    const { container } = await show({
      session: session(["IDENTITY.USER_READ"]),
      organizationId: ORG,
      userId: "gone",
    });
    expect(container.textContent).toBe("");
  });
});

import { describe, expect, it } from "vitest";
import { globalKey, orgKey, type AppQueryKey, type OrgKey } from "./keys";

describe("query keys", () => {
  it("start with the organization", () => {
    expect(orgKey("o1", "catalog", "products", "list", { q: "milk" })).toEqual([
      "org",
      "o1",
      "catalog",
      "products",
      "list",
      { q: "milk" },
    ]);
  });

  it("mark the few global lists", () => {
    expect(globalKey("catalog", "uoms")).toEqual(["global", "catalog", "uoms"]);
  });

  it("extend with spread and stay org keys", () => {
    const all = orgKey("o1", "catalog", "products");
    const list: OrgKey = [...all, "list"] as const;
    expect(list.slice(0, 2)).toEqual(["org", "o1"]);
  });

  it("refuse a key without an organization where an app key is expected", () => {
    const use = (key: AppQueryKey) => key;
    // @ts-expect-error — a bare key has no organization: it would mix companies in one cache
    use(["catalog", "products"]);
    // @ts-expect-error — "org" without an id is not an org key
    use(["org"]);
    expect(use(orgKey("o1", "x"))).toBeTruthy();
  });
});

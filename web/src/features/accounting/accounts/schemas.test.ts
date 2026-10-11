import { describe, expect, it } from "vitest";
import { ACCOUNT_FILTERS, accountFormSchema, type AccountFormValues } from "./schemas";
import { parseSearchParams } from "@/lib/url/search-params";

const values = (over: Partial<AccountFormValues> = {}): AccountFormValues => ({
  code: "1150",
  name: "Petty cash",
  accountType: "ASSET",
  normalBalance: "DEBIT",
  parentId: "",
  postable: true,
  role: "",
  ...over,
});
const issue = (v: AccountFormValues, editing: boolean, path: string) =>
  accountFormSchema(editing)
    .safeParse(v)
    .error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("account form", () => {
  it("a new account needs a valid code", () => {
    expect(accountFormSchema(false).safeParse(values()).success).toBe(true);
    expect(issue(values({ code: "" }), false, "code")).toBeTruthy();
    expect(issue(values({ code: "bad code!" }), false, "code")).toMatch(/Letters, digits/);
  });

  it("an existing account's code is not checked (it is shown, never edited)", () => {
    expect(issue(values({ code: "" }), true, "code")).toBeUndefined();
  });

  it("a name is always needed", () => {
    expect(issue(values({ name: "  " }), false, "name")).toBe("Enter a name.");
    expect(issue(values({ name: "" }), true, "name")).toBe("Enter a name.");
  });

  it("a role must be one the backend knows", () => {
    expect(accountFormSchema(false).safeParse(values({ role: "AR_CONTROL" })).success).toBe(true);
    expect(accountFormSchema(false).safeParse(values({ role: "NOPE" as never })).success).toBe(false);
  });

  it("the URL status filter keeps ACTIVE/ARCHIVED and ignores anything else", () => {
    expect(parseSearchParams(ACCOUNT_FILTERS, { status: "ARCHIVED" }).status).toBe("ARCHIVED");
    expect(parseSearchParams(ACCOUNT_FILTERS, { status: "gone" }).status).toBeUndefined();
  });
});

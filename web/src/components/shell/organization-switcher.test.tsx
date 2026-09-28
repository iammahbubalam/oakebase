import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { OrganizationSwitcher } from "./organization-switcher.client";

const calls: string[] = [];
const push = vi.fn((url: string) => calls.push(`push ${url}`));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push }),
  usePathname: () => "/demo/catalog/products",
  useSearchParams: () => new URLSearchParams("q=milk"),
}));

function setup(
  options = [
    { slug: "demo", name: "Demo Dairy" },
    { slug: "main", name: "Main Traders" },
  ],
) {
  const client = new QueryClient();
  client.setQueryData(["org", "demo-id", "products"], ["a row of Demo"]);
  vi.spyOn(client, "clear").mockImplementation(function (this: QueryClient) {
    calls.push("clear");
    QueryClient.prototype.clear.call(this);
  });
  render(
    <QueryClientProvider client={client}>
      <OrganizationSwitcher current={{ slug: "demo", name: "Demo Dairy" }} options={options} />
    </QueryClientProvider>,
  );
  return client;
}

describe("OrganizationSwitcher", () => {
  afterEach(cleanup);

  it("clears the cache before navigating to the same page in the other organization", () => {
    calls.length = 0;
    const client = setup();
    fireEvent.change(screen.getByLabelText("Organization"), { target: { value: "main" } });
    expect(calls).toEqual(["clear", "push /main/catalog/products?q=milk"]);
    expect(client.getQueryData(["org", "demo-id", "products"])).toBeUndefined();
  });

  it("is only a label when the user can see one organization", () => {
    setup([{ slug: "demo", name: "Demo Dairy" }]);
    expect(screen.queryByLabelText("Organization")).toBeNull();
    expect(screen.getByText("Demo Dairy")).toBeTruthy();
  });
});

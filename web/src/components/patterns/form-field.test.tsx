import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Input } from "@/components/ui/input";
import { FormField } from "./form-field";

describe("FormField", () => {
  afterEach(cleanup);

  it("links the label, the hint and the error to the control", () => {
    render(
      <FormField label="Code" required description="Cannot change later." error="Enter a code.">
        {(field) => <Input {...field} />}
      </FormField>,
    );
    const input = screen.getByLabelText(/Code/);
    expect(input).toHaveAttribute("aria-invalid", "true");
    expect(input).toHaveAccessibleDescription("Cannot change later. Enter a code.");
    expect(screen.getByText("(required)")).toBeTruthy();
  });

  it("is valid without an error", () => {
    render(<FormField label="Name">{(field) => <Input {...field} />}</FormField>);
    expect(screen.getByLabelText("Name")).toHaveAttribute("aria-invalid", "false");
  });
});

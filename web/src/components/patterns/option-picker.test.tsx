import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { OptionPicker, matchOption, type PickerOption } from "./option-picker.client";

const options: PickerOption[] = [
  { id: "1", label: "MILK-1L — Fresh milk 1 L", keys: ["MILK-1L"] },
  { id: "2", label: "MILK-2L — Fresh milk 2 L", keys: ["MILK-2L"] },
  { id: "3", label: "GHEE-500 — Ghee 500 g", keys: ["GHEE-500"] },
];

describe("matchOption", () => {
  it("an exact label or an exact code selects", () => {
    expect(matchOption(options, "MILK-1L — Fresh milk 1 L")?.id).toBe("1");
    expect(matchOption(options, "milk-2l")?.id).toBe("2");
  });

  it("a unique fragment selects; an ambiguous one selects nothing", () => {
    expect(matchOption(options, "ghee")?.id).toBe("3");
    expect(matchOption(options, "milk")).toBeUndefined();
  });

  it("empty or unknown text selects nothing", () => {
    expect(matchOption(options, "  ")).toBeUndefined();
    expect(matchOption(options, "butter")).toBeUndefined();
  });
});

function Harness({ onChange }: { onChange: (id: string) => void }) {
  const [value, setValue] = useState("");
  return (
    <OptionPicker
      aria-label="Product"
      options={options}
      value={value}
      onChange={(id) => {
        setValue(id);
        onChange(id);
      }}
    />
  );
}

describe("OptionPicker", () => {
  afterEach(cleanup);

  it("offers every option as a suggestion", () => {
    const { container } = render(<Harness onChange={vi.fn()} />);
    expect(container.querySelectorAll("datalist option")).toHaveLength(3);
  });

  it("typing a code selects it, and leaving the box shows the full label", () => {
    const onChange = vi.fn();
    render(<Harness onChange={onChange} />);
    const box = screen.getByLabelText("Product") as HTMLInputElement;
    fireEvent.change(box, { target: { value: "GHEE-500" } });
    expect(onChange).toHaveBeenLastCalledWith("3");
    fireEvent.blur(box);
    expect(box.value).toBe("GHEE-500 — Ghee 500 g");
  });

  it("text that matches nothing clears the selection and is dropped on leave", () => {
    const onChange = vi.fn();
    render(<Harness onChange={onChange} />);
    const box = screen.getByLabelText("Product") as HTMLInputElement;
    fireEvent.change(box, { target: { value: "GHEE-500" } });
    fireEvent.change(box, { target: { value: "butte" } });
    expect(onChange).toHaveBeenLastCalledWith("");
    fireEvent.blur(box);
    expect(box.value).toBe("");
  });

  it("is a combobox for assistive technology", () => {
    render(<Harness onChange={vi.fn()} />);
    expect(screen.getByRole("combobox", { name: "Product" })).toBeTruthy();
  });
});

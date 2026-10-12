import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { OptionPicker, matchOption, suggestionsFor, type PickerOption } from "./option-picker.client";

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

describe("suggestionsFor", () => {
  it("matches the label or the code, everything when nothing is typed, capped", () => {
    expect(suggestionsFor(options, "")).toHaveLength(3);
    expect(suggestionsFor(options, "ghee").map((o) => o.id)).toEqual(["3"]);
    expect(suggestionsFor(options, "milk-2").map((o) => o.id)).toEqual(["2"]);
    const many = Array.from({ length: 80 }, (_, i) => ({ id: String(i), label: `Item ${i}` }));
    expect(suggestionsFor(many, "")).toHaveLength(50);
  });
});

describe("OptionPicker", () => {
  afterEach(cleanup);

  it("opens a list of suggestions of its own (not the browser's datalist) when the box is focused", () => {
    const { container } = render(<Harness onChange={vi.fn()} />);
    expect(screen.queryByRole("listbox")).toBeNull();
    fireEvent.focus(screen.getByLabelText("Product"));
    expect(screen.getAllByRole("option")).toHaveLength(3);
    expect(container.querySelector("datalist")).toBeNull();
  });

  it("typing narrows the suggestions; clicking one picks it and closes the list", () => {
    const onChange = vi.fn();
    render(<Harness onChange={onChange} />);
    const box = screen.getByLabelText("Product") as HTMLInputElement;
    fireEvent.change(box, { target: { value: "milk" } });
    expect(screen.getAllByRole("option").map((o) => o.textContent)).toEqual([
      "MILK-1L — Fresh milk 1 L",
      "MILK-2L — Fresh milk 2 L",
    ]);
    fireEvent.mouseDown(screen.getByRole("option", { name: /2 L/ }));
    expect(onChange).toHaveBeenLastCalledWith("2");
    expect(screen.queryByRole("listbox")).toBeNull();
    expect(box.value).toBe("MILK-2L — Fresh milk 2 L");
  });

  it("arrow keys move and Enter picks (without submitting a form); Escape closes", () => {
    const onChange = vi.fn();
    render(<Harness onChange={onChange} />);
    const box = screen.getByLabelText("Product");
    fireEvent.focus(box);
    fireEvent.keyDown(box, { key: "ArrowDown" });
    fireEvent.keyDown(box, { key: "ArrowDown" });
    expect(box.getAttribute("aria-activedescendant")).toBe(screen.getAllByRole("option")[2]!.id);
    const enter = new KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true });
    box.dispatchEvent(enter);
    expect(onChange).toHaveBeenLastCalledWith("3");
    expect(enter.defaultPrevented).toBe(true);
    fireEvent.focus(box);
    fireEvent.keyDown(box, { key: "Escape" });
    expect(screen.queryByRole("listbox")).toBeNull();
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

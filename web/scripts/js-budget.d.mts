export const BUDGETS: Record<"login" | "simple" | "list" | "form", number>;
export function pageType(route: string): "login" | "simple" | "list" | "form";
export function measure(): { route: string; chunks: number; kib: number }[];

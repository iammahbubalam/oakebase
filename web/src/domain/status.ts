/**
 * How a backend status looks: its business word and a tone. Every status map is written
 * `satisfies Record<TheStatus, StatusMeta>`, so a status the backend adds (the generated union grows)
 * is a type error until someone gives it a label — never a blank badge (rule J2).
 */
export type StatusTone = "neutral" | "info" | "success" | "warning" | "danger";

export type StatusMeta = { label: string; tone: StatusTone };

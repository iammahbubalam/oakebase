import { api, unwrap } from "@/data/api/browser";
import { toMySessionRow, type MySessionRow } from "./mappers";

export async function fetchMySessions(): Promise<MySessionRow[]> {
  const sessions = await unwrap(api.GET("/api/v1/me/sessions"));
  return sessions.map(toMySessionRow);
}

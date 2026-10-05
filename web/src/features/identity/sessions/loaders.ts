import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { toMySessionRow, type MySessionRow } from "./mappers";

export async function loadMySessions(): Promise<MySessionRow[]> {
  const sessions = await unwrap(serverApi.GET("/api/v1/me/sessions"));
  return sessions.map(toMySessionRow);
}

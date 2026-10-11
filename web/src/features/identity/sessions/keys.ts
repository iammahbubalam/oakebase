import { globalKey } from "@/data/query/keys";

/** Cache keys for the current user's active sessions: about the signed-in person, not about one organization (rule D5). */
export const mySessionsKeys = {
  all: () => globalKey("me", "sessions"),
};

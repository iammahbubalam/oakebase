/** Cache keys for current user's active sessions. */
export const mySessionsKeys = {
  all: () => ["me", "sessions"] as const,
};

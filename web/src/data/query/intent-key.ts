import { useCallback, useState } from "react";

/**
 * One `Idempotency-Key` per user intent (rule E1): created when the form or dialog mounts, the same
 * for every retry of that intent — a retry after a lost answer replays instead of creating a second
 * document — and new only once the intent completes (`renew`) or the form is closed and reopened
 * (a new mount).
 */
export function useIntentKey(): { key: string; renew: () => void } {
  const [key, setKey] = useState(() => crypto.randomUUID());
  const renew = useCallback(() => setKey(crypto.randomUUID()), []);
  return { key, renew };
}

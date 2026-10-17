import { useMutation, useQueryClient, type QueryKey } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { toast } from "sonner";
import type { ApiError } from "@/data/api/errors";
import { useIntentKey } from "./intent-key";

/** Shown when a write is refused for access: the screen was out of date, and has just been redrawn. */
export const STALE_ACCESS_NOTICE = "This isn't available to you here any more. The page was refreshed.";

/** Shown when the thing was already done by someone else; the page has just been redrawn. */
export const ALREADY_DONE_NOTICE = "Someone already acted on this. The page was refreshed.";

/** What `call` receives besides the variables. */
export type MutationContext = {
  /**
   * This intent's key. Put it in `params.header["Idempotency-Key"]`: the generated types already
   * *require* the header on the 25 document writes and accept it on the 22 master-data creates, so
   * forgetting it where it is needed does not compile.
   */
  idempotencyKey: string;
};

export type ApiMutationOptions<TVariables, TData> = {
  /** The one API call, through the browser client and `unwrap` (so failures are ApiErrors). */
  call: (variables: TVariables, context: MutationContext) => Promise<TData>;
  /**
   * What this write made stale — required, so every mutation states it (rule E6). `() => []` is a
   * visible decision, not an omission.
   */
  invalidates: (data: TData, variables: TVariables) => readonly QueryKey[];
  /** Also re-render the server-rendered parts of the page (`router.refresh()`). */
  refresh?: boolean;
  /**
   * Codes that mean "someone else got there first" (a transfer already sent, an order already cancelled): not a fault to fix but a
   * screen out of date. One calm notice and one redraw, like a stale access answer; the form still shows the refusal.
   */
  alreadyDone?: readonly string[];
  /**
   * Redraw the page when the write fails too — for a write made of several calls (preparing drafts in batches), where the calls
   * before the failing one are real and the page must show them.
   */
  refreshOnError?: boolean;
  onSuccess?: (data: TData, variables: TVariables) => void;
};

/**
 * The one way to write (ADR-008). Never retried (the client's default); an error comes back as an
 * ApiError for the form to show (`describe()`), and the form keeps its values — nothing here resets
 * it. On success: the declared keys are invalidated, the page refreshed if asked, and the intent key
 * renewed so the next submission is a new intent.
 *
 * `If-Match` for master-data `PUT`s: pass `ifMatch(record.version)` in `params.header` inside
 * `call` — the generated types require it on those 17 endpoints.
 */
export function useApiMutation<TVariables, TData>(options: ApiMutationOptions<TVariables, TData>) {
  const queryClient = useQueryClient();
  const router = useRouter();
  const intent = useIntentKey();

  const mutation = useMutation<TData, ApiError, TVariables>({
    mutationFn: (variables) => options.call(variables, { idempotencyKey: intent.key }),
    retry: false,
    onError: (error) => {
      // A write the page offered was refused for access (403 `COMMON.FORBIDDEN`; the role rules R2–R4 are 403 too but are answers, not staleness) or aimed at something out of reach / gone (404): what this
      // person may do changed since the page was drawn (a role revoked, a place moved). Say so once, calmly, and redraw the
      // page so it offers what is true now. Never retried (guide §3.6 rule 5); the form still shows the refusal.
      if (
        (error.category === "forbidden" && error.code === "COMMON.FORBIDDEN") ||
        error.category === "not_found"
      ) {
        toast.message(STALE_ACCESS_NOTICE);
        router.refresh();
      } else if (options.alreadyDone?.includes(error.code)) {
        toast.message(ALREADY_DONE_NOTICE);
        router.refresh();
      }
      if (options.refreshOnError) router.refresh();
      // The key was already used (by an attempt whose answer was lost, or with different values): the same key would
      // be refused forever. The message tells the user to check the list first; their next save is a new attempt.
      if (error.category === "idempotency_conflict") intent.renew();
    },
    onSuccess: async (data, variables) => {
      intent.renew();
      await Promise.all(
        options.invalidates(data, variables).map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      );
      if (options.refresh) router.refresh();
      options.onSuccess?.(data, variables);
    },
  });

  return Object.assign(mutation, { intentKey: intent.key });
}

/** The `If-Match` value for a record's `version` — the backend's ETag is the quoted version. */
export function ifMatch(version: number): string {
  return `"${version}"`;
}

import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { mySessionsKeys } from "./keys";

export function useEndSession() {
  return useApiMutation({
    call: (sessionId: string) =>
      unwrap(
        api.DELETE("/api/v1/me/sessions/{id}", {
          params: { path: { id: sessionId } },
        }),
      ),
    invalidates: () => [mySessionsKeys.all()],
    refresh: true,
  });
}

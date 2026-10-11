import { LaptopIcon, ShieldCheckIcon } from "lucide-react";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { PageHeader } from "@/components/patterns/page-header";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { sortSessions, type MySessionRow } from "../mappers";
import { EndSessionButton } from "./end-session-button.client";

export function SessionsPage({ sessions, timeZone }: { sessions: MySessionRow[]; timeZone: string | null }) {
  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <PageHeader
        title="My sessions"
        description="Active sign-in sessions for your account across all devices and browsers."
      />

      <div
        role="status"
        className="flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
      >
        <ShieldCheckIcon className="size-4" aria-hidden />
        If you suspect an unfamiliar device or lost access to a phone, end that session immediately.
      </div>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-2">
            <CardTitle>Active sessions</CardTitle>
            <Badge variant="secondary">{sessions.length}</Badge>
          </div>
        </CardHeader>
        <CardContent>
          {sessions.length === 0 ? (
            <p className="text-sm text-muted-foreground">No active sessions found.</p>
          ) : (
            <ul className="divide-y text-sm">
              {sortSessions(sessions).map((session) => (
                <li
                  key={session.id}
                  className="flex items-start justify-between gap-4 py-4 first:pt-0 last:pb-0"
                >
                  <div className="flex items-start gap-3">
                    <div className="mt-1 rounded-md border p-2 text-muted-foreground">
                      <LaptopIcon className="size-5" aria-hidden />
                    </div>
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-medium text-foreground">{session.deviceLabel}</span>
                        {session.current && <Badge variant="secondary">This device</Badge>}
                        {session.lastSeenFrom && (
                          <span className="font-mono text-xs text-muted-foreground">
                            ({session.lastSeenFrom})
                          </span>
                        )}
                      </div>
                      <p className="text-xs text-muted-foreground">
                        Signed in: <DateTimeText instant={session.signedInAt} timeZone={timeZone} />
                      </p>
                      <p className="text-xs text-muted-foreground">
                        Last active:{" "}
                        {session.lastUsedAt ? (
                          <DateTimeText instant={session.lastUsedAt} timeZone={timeZone} />
                        ) : (
                          "Just now"
                        )}
                      </p>
                    </div>
                  </div>
                  <EndSessionButton sessionId={session.id} current={session.current} />
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

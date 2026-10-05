import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SessionsPage } from "@/features/identity";
import { loadMySessions } from "@/features/identity/server";

export const metadata: Metadata = { title: "My sessions" };

export default async function MySessionsRoute({ params }: PageProps<"/[org]/account/sessions">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { organization } = workspace.data;

  const sessions = await attempt(() => loadMySessions());
  if (!sessions.ok) return <ErrorState error={sessions.error} />;

  return <SessionsPage sessions={sessions.data} timeZone={organization.timezone} />;
}

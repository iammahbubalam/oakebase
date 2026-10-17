import type { Session } from "@/domain/access";
import { loadUserName } from "../loaders";
import { canReadUsers } from "../policies";

/**
 * "Recorded by Jane Doe" under a document or a journal entry. The server sends only the id of the person who recorded it
 * (a name needs `IDENTITY.USER_READ`, which a cashier does not hold), so the name is looked up here and only for someone who may
 * read users — everyone else sees nothing, never a raw id. A record the system wrote itself (no id), or a person no longer found,
 * shows nothing too.
 */
export async function RecordedBy({
  session,
  organizationId,
  userId,
}: {
  session: Session;
  organizationId: string;
  userId: string | null | undefined;
}) {
  if (!userId || !canReadUsers(session, organizationId)) return null;
  const name = await loadUserName(organizationId, userId);
  if (!name) return null;
  return (
    <p className="mt-6 text-sm text-muted-foreground">
      Recorded by <span className="font-medium text-foreground">{name}</span>
    </p>
  );
}

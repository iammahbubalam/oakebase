import { EmptyState } from "@/components/patterns/empty-state";

/** Inside the shell: a record or page that does not exist or is not this user's — same words either way (rule F5). */
export default function OrganizationNotFound() {
  return <EmptyState title="Not found, or not available to you." />;
}

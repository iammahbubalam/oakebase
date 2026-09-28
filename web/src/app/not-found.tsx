import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";

/** Anything that does not exist — or that this user may not see: the wording never tells them apart (rule F5). */
export default function NotFound() {
  return (
    <main className="mx-auto w-full max-w-lg p-6 pt-24">
      <EmptyState title="Not found, or not available to you.">
        <Link href="/" className="underline underline-offset-4">
          Go to the start page
        </Link>
      </EmptyState>
    </main>
  );
}

import { LockIcon } from "lucide-react";

/** A page the user reached but may not use. Never says whether a specific record exists (rule F5). */
export function NoPermission({ what }: { what?: string }) {
  return (
    <div className="flex flex-col items-center gap-2 rounded-lg border border-dashed p-10 text-center">
      <LockIcon className="size-6 text-muted-foreground" aria-hidden />
      <p className="font-medium">You don&apos;t have access to {what ?? "this page"}.</p>
      <p className="text-sm text-muted-foreground">Ask an administrator if you need it.</p>
    </div>
  );
}

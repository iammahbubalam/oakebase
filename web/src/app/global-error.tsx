"use client"; // Next requires error boundaries to be Client Components

import { useEffect } from "react";
import "./globals.css";
import { reportClientError } from "@/components/patterns/boundary-error.client";

/** The last resort: the root layout itself failed, so this renders its own document. */
export default function GlobalError({
  error,
  retry,
}: {
  error: Error & { digest?: string };
  retry: () => void;
}) {
  useEffect(() => {
    reportClientError(error, window.location.pathname);
  }, [error]);
  return (
    <html lang="en">
      <body className="flex min-h-screen items-center justify-center p-6">
        <div role="alert" className="max-w-md text-center">
          <h1 className="text-lg font-semibold">Something went wrong.</h1>
          <p className="mt-2 text-sm text-muted-foreground">
            Try again. If it keeps happening, give support this reference:{" "}
            <span className="font-mono select-all">{error.digest ?? "—"}</span>
          </p>
          <button
            type="button"
            onClick={retry}
            className="mt-4 rounded-lg border px-3 py-1.5 text-sm hover:bg-muted"
          >
            Try again
          </button>
        </div>
      </body>
    </html>
  );
}

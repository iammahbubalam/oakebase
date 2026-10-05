import Link from "next/link";
import { orgPath } from "@/lib/url/org-path";
import { SignOutButton } from "./sign-out-button.client";

/**
 * The top bar, rendered on the server. `menu` is the small-screen menu button and `children` the
 * organization switcher — the two client leaves, handed in by the layout.
 */
export function Topbar({
  displayName,
  orgSlug,
  menu,
  children,
}: {
  displayName: string;
  orgSlug?: string;
  menu?: React.ReactNode;
  children?: React.ReactNode;
}) {
  return (
    <header className="flex h-14 items-center gap-3 border-b px-4">
      {menu}
      <span className="shrink-0 font-semibold">Oakebase</span>
      {children}
      <div className="ml-auto flex shrink-0 items-center gap-2">
        {orgSlug ? (
          <Link
            href={orgPath(orgSlug, "/account/sessions")}
            className="hidden text-sm text-muted-foreground hover:text-foreground hover:underline sm:inline"
            title="My sessions"
          >
            {displayName}
          </Link>
        ) : (
          <span className="hidden text-sm text-muted-foreground sm:inline">{displayName}</span>
        )}
        <SignOutButton />
      </div>
    </header>
  );
}

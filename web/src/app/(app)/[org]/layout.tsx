import { ErrorState } from "@/components/patterns/error-state.client";
import { OrganizationSwitcher } from "@/components/shell/organization-switcher.client";
import { QueryProvider } from "@/components/shell/query-provider.client";
import { Sidebar } from "@/components/shell/sidebar.client";
import { MobileMenu } from "@/components/shell/mobile-menu.client";
import { RefreshOnFocus } from "@/components/shell/refresh-on-focus.client";
import { Toaster } from "@/components/shell/toaster.client";
import { Topbar } from "@/components/shell/topbar";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { visibleMenu } from "@/features/registry";

/**
 * The signed-in shell for one organization (ADR-012). The organization in the URL is untrusted:
 * it is resolved against what this user may see, and anything else is the 404 page. The shell's
 * client leaves receive plain props — the menu is already filtered here, on the server.
 */
export default async function OrganizationLayout({ children, params }: LayoutProps<"/[org]">) {
  const { org } = await params;
  const loaded = await attempt(() => loadWorkspace(org));
  // The backend is unreachable or failing: no shell to draw — say so, with "Try again".
  if (!loaded.ok) {
    return (
      <main className="mx-auto w-full max-w-lg p-6 pt-24">
        <ErrorState error={loaded.error} />
      </main>
    );
  }
  const { session, organization, organizations } = loaded.data;
  const options = organizations.map((o) => ({ slug: o.slug, name: o.name }));

  const menu = visibleMenu(session, organization.id);

  return (
    <QueryProvider>
      <a
        href="#content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:rounded-md focus:bg-background focus:px-3 focus:py-2 focus:ring-2"
      >
        Skip to content
      </a>
      <div className="flex min-h-screen flex-col">
        {/* On paper the page is a document: whose it is at the top, no application around it. */}
        <div className="hidden border-b pb-2 print:block">
          <p className="text-lg font-semibold">{organization.name}</p>
        </div>
        <div className="print:hidden">
          <Topbar
            displayName={session.displayName}
            orgSlug={organization.slug}
            menu={<MobileMenu entries={menu} orgSlug={organization.slug} />}
          >
            <OrganizationSwitcher
              current={{ slug: organization.slug, name: organization.name }}
              options={options}
            />
          </Topbar>
        </div>
        <div className="flex flex-1">
          <aside className="hidden w-56 shrink-0 border-r md:block print:hidden">
            <Sidebar entries={menu} orgSlug={organization.slug} />
          </aside>
          <main id="content" tabIndex={-1} className="min-w-0 flex-1 p-4 outline-none md:p-6 print:p-0">
            {children}
          </main>
        </div>
      </div>
      {/* Toasts exist only for signed-in actions; the login page does not pay for them. */}
      <Toaster />
      <RefreshOnFocus />
    </QueryProvider>
  );
}

import { OrganizationSwitcher } from "@/components/shell/organization-switcher.client";
import { QueryProvider } from "@/components/shell/query-provider.client";
import { Sidebar } from "@/components/shell/sidebar.client";
import { Topbar } from "@/components/shell/topbar.client";
import { requireSession } from "@/data/session/get-session";
import { resolveOrganization, visibleOrganizations } from "@/data/session/resolve-organization";
import { visibleMenu } from "@/features/registry";

/**
 * The signed-in shell for one organization (ADR-012). The organization in the URL is untrusted:
 * it is resolved against what this user may see, and anything else is the 404 page. The shell's
 * client leaves receive plain props — the menu is already filtered here, on the server.
 */
export default async function OrganizationLayout({ children, params }: LayoutProps<"/[org]">) {
  const [{ org }, session] = await Promise.all([params, requireSession()]);
  const [organization, organizations] = await Promise.all([resolveOrganization(org), visibleOrganizations()]);
  const options = organizations.map((o) => ({ slug: o.slug, name: o.name }));

  return (
    <QueryProvider>
      <div className="flex min-h-screen flex-col">
        <Topbar displayName={session.displayName}>
          <OrganizationSwitcher
            current={{ slug: organization.slug, name: organization.name }}
            options={options}
          />
        </Topbar>
        <div className="flex flex-1">
          <aside className="hidden w-56 shrink-0 border-r md:block">
            <Sidebar entries={visibleMenu(session, organization.id)} orgSlug={organization.slug} />
          </aside>
          <main className="min-w-0 flex-1 p-6">{children}</main>
        </div>
      </div>
    </QueryProvider>
  );
}

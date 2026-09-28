import { Sidebar } from "@/components/shell/sidebar.client";
import { Topbar } from "@/components/shell/topbar.client";
import { WorkspaceProvider } from "@/data/session/workspace-provider.client";
import { MENU } from "@/features/registry";

export default function AppLayout({ children }: { children: React.ReactNode }) {
  return (
    <WorkspaceProvider>
      <div className="flex min-h-screen flex-col">
        <Topbar />
        <div className="flex flex-1">
          <aside className="hidden w-56 shrink-0 border-r md:block">
            <Sidebar entries={MENU} />
          </aside>
          <main className="min-w-0 flex-1 p-6">{children}</main>
        </div>
      </div>
    </WorkspaceProvider>
  );
}

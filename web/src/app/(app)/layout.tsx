import { Sidebar } from "@/components/app-shell/sidebar";
import { Topbar } from "@/components/app-shell/topbar";
import { WorkspaceProvider } from "@/lib/session/workspace";

export default function AppLayout({ children }: { children: React.ReactNode }) {
  return (
    <WorkspaceProvider>
      <div className="flex min-h-screen flex-col">
        <Topbar />
        <div className="flex flex-1">
          <aside className="hidden w-56 shrink-0 border-r md:block">
            <Sidebar />
          </aside>
          <main className="min-w-0 flex-1 p-6">{children}</main>
        </div>
      </div>
    </WorkspaceProvider>
  );
}

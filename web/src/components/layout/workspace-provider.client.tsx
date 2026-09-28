"use client"; // client-side session context from /me — replaced by the server-side session in W-010/W-023

import { useQuery } from "@tanstack/react-query";
import { createContext, useContext, useMemo, useState } from "react";
import { api, unwrap } from "@/data/api/browser";
import type { components } from "@/data/api/schema";

export type Me = components["schemas"]["MeView"];
export type Organization = components["schemas"]["OrganizationView"];

type Workspace = {
  me: Me | undefined;
  organizations: Organization[];
  /** The organization every screen works in. Most endpoints take it as `organizationId`. */
  organization: Organization | undefined;
  setOrganizationId: (id: string) => void;
  /** Whether the user holds `permission` anywhere — for showing or hiding a whole section.
   *  Scope-blind by design (see the backend's MeController): the backend still decides per call. */
  can: (permission: string) => boolean;
  isLoading: boolean;
};

const WorkspaceContext = createContext<Workspace | null>(null);
const STORAGE_KEY = "oke.organizationId";

function readStoredOrg(): string | null {
  try {
    return window.localStorage.getItem(STORAGE_KEY);
  } catch {
    return null;
  }
}

export function WorkspaceProvider({ children }: { children: React.ReactNode }) {
  const me = useQuery({ queryKey: ["me"], queryFn: () => unwrap(api.GET("/api/v1/me")) });
  const orgs = useQuery({
    queryKey: ["organizations"],
    queryFn: () => unwrap(api.GET("/api/v1/organizations")),
  });
  // Read once on the client. The server render has no organizations yet (they load client-side),
  // so this cannot cause a hydration mismatch.
  const [selectedId, setSelectedId] = useState<string | null>(() =>
    typeof window === "undefined" ? null : readStoredOrg(),
  );

  const value = useMemo<Workspace>(() => {
    const organizations = orgs.data ?? [];
    const organization = organizations.find((o) => o.id === selectedId) ?? organizations[0];
    const permissions = new Set(me.data?.permissions ?? []);
    return {
      me: me.data,
      organizations,
      organization,
      setOrganizationId: (id) => {
        setSelectedId(id);
        try {
          window.localStorage.setItem(STORAGE_KEY, id);
        } catch {
          /* a remembered choice is a convenience only */
        }
      },
      can: (permission) => Boolean(me.data?.superAdmin) || permissions.has(permission),
      isLoading: me.isLoading || orgs.isLoading,
    };
  }, [me.data, me.isLoading, orgs.data, orgs.isLoading, selectedId]);

  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>;
}

export function useWorkspace(): Workspace {
  const ctx = useContext(WorkspaceContext);
  if (!ctx) throw new Error("useWorkspace must be used inside <WorkspaceProvider>");
  return ctx;
}

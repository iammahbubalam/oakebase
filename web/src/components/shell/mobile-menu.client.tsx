"use client"; // opening and closing the menu on small screens

import { MenuIcon } from "lucide-react";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import type { MenuEntry } from "./menu";
import { Sidebar } from "./sidebar.client";

/** The same menu as the sidebar, in a panel from the left, for screens too narrow for the sidebar. */
export function MobileMenu({ entries, orgSlug }: { entries: MenuEntry[]; orgSlug: string }) {
  const [open, setOpen] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger
        render={<Button variant="ghost" size="icon" className="md:hidden" aria-label="Open menu" />}
      >
        <MenuIcon />
      </DialogTrigger>
      <DialogContent className="top-0 left-0 h-full max-h-none w-72 max-w-[80vw] translate-x-0 translate-y-0 content-start rounded-none p-0 sm:max-w-72">
        <DialogTitle className="px-4 pt-4">Menu</DialogTitle>
        <Sidebar entries={entries} orgSlug={orgSlug} onNavigate={() => setOpen(false)} />
      </DialogContent>
    </Dialog>
  );
}

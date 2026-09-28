import { HomeShortcuts } from "@/features/organization";
import { MENU } from "@/features/registry";

export default function HomePage() {
  return <HomeShortcuts entries={MENU.filter((entry) => entry.href !== "/")} />;
}

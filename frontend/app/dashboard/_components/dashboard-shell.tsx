import type { ReactNode } from "react";
import type { AccountProfile } from "@/lib/auth/session";
import Topbar from "./topbar";

export default function DashboardShell({ children, profile }: { children: ReactNode; profile: AccountProfile }) {
  return (
    <div className="pp-shell">
      <Topbar profile={profile} />
      <main className="pp-content">{children}</main>
    </div>
  );
}

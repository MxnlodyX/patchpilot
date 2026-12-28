"use client";

import { useSelectedLayoutSegment } from "next/navigation";
import { useState, type ReactNode } from "react";
import { dashboardSections } from "../navigation";
import Sidebar from "./sidebar";
import Topbar from "./topbar";

export default function DashboardShell({ children }: { children: ReactNode }) {
  const activeSegment = useSelectedLayoutSegment();
  const section = dashboardSections.find(({ segment }) => segment === activeSegment);
  const [sidebarCollapsed, setSidebarCollapsed] = useState(false);
  const [mobileSidebarOpen, setMobileSidebarOpen] = useState(false);

  return (
    <div className="relative flex min-h-svh flex-col bg-[#0b0b0d] font-sans text-zinc-100 scheme-dark md:flex-row">
      <Sidebar
        activeSegment={activeSegment}
        className={`${mobileSidebarOpen ? "flex" : "hidden"} ${sidebarCollapsed ? "md:hidden" : "md:flex"}`}
        onCollapse={() => setSidebarCollapsed(true)}
        onMobileClose={() => setMobileSidebarOpen(false)}
      />
      <div className="flex min-w-0 flex-1 flex-col">
        <Topbar
          sectionLabel={section?.label ?? "Dashboard"}
          sidebarCollapsed={sidebarCollapsed}
          mobileSidebarOpen={mobileSidebarOpen}
          onExpandSidebar={() => setSidebarCollapsed(false)}
          onToggleMobileSidebar={() => setMobileSidebarOpen((open) => !open)}
        />
        <main className="flex-1 p-4 md:p-6 lg:p-8">{children}</main>
      </div>
    </div>
  );
}

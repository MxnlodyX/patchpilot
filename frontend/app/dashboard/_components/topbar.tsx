import DashboardIcon from "./dashboard-icon";

const toggleClass = "grid size-8 shrink-0 cursor-pointer place-items-center rounded-md text-zinc-400 hover:bg-zinc-800 hover:text-white focus-visible:outline-indigo-400";

export default function Topbar({
  sectionLabel,
  sidebarCollapsed,
  mobileSidebarOpen,
  onExpandSidebar,
  onToggleMobileSidebar,
}: {
  sectionLabel: string;
  sidebarCollapsed: boolean;
  mobileSidebarOpen: boolean;
  onExpandSidebar: () => void;
  onToggleMobileSidebar: () => void;
}) {
  return (
    <header className="relative z-30 flex h-15 shrink-0 items-center justify-between gap-3 border-b border-zinc-800 bg-[#0b0b0d] px-4 sm:px-6 lg:px-8">
      <div className="flex min-w-0 items-center gap-2 sm:gap-3">
        <button
          type="button"
          aria-label={mobileSidebarOpen ? "Close sidebar" : "Open sidebar"}
          aria-expanded={mobileSidebarOpen}
          aria-controls="dashboard-sidebar"
          onClick={onToggleMobileSidebar}
          className={`${toggleClass} md:hidden`}
        >
          <DashboardIcon name="menu" />
        </button>
        {sidebarCollapsed && (
          <button
            type="button"
            aria-label="Expand sidebar"
            aria-controls="dashboard-sidebar"
            onClick={onExpandSidebar}
            className={`${toggleClass} hidden md:grid`}
          >
            <DashboardIcon name="panel" className="size-4 -scale-x-100" />
          </button>
        )}
        <nav aria-label="Breadcrumb">
          <ol className="flex items-center gap-2.5 text-[13px] sm:gap-3">
            <li className="hidden text-zinc-400 min-[380px]:block">Workspace</li>
            <li aria-hidden="true" className="hidden text-zinc-500 min-[380px]:block">
              <DashboardIcon name="chevron" className="size-3" />
            </li>
            <li aria-current="page" className="font-semibold text-zinc-100">{sectionLabel}</li>
          </ol>
        </nav>
      </div>

      <div className="flex shrink-0 items-center gap-2 sm:gap-3">
        <button
          type="button"
          disabled
          aria-label="Search workspace"
          className="inline-flex h-9 items-center gap-2.5 rounded-lg border border-zinc-800 bg-[#161618] px-2.5 text-left text-[13px] text-zinc-400 sm:w-52 lg:w-[253px]"
        >
          <DashboardIcon name="search" />
          <span className="hidden sm:inline">Search anything…</span>
        </button>
        <button type="button" disabled aria-label="Notifications" className="grid size-8 place-items-center rounded-md text-zinc-400">
          <DashboardIcon name="bell" className="size-5" />
        </button>
        <div className="border-l border-zinc-800 pl-2 sm:pl-3">
          <button type="button" disabled aria-label="Help" className="grid size-8 place-items-center rounded-md text-zinc-400">
            <DashboardIcon name="help" className="size-4.5" />
          </button>
        </div>
      </div>
    </header>
  );
}

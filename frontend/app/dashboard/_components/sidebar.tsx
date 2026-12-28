import Link from "next/link";
import { dashboardNavigation } from "../navigation";
import DashboardIcon from "./dashboard-icon";

export default function Sidebar({
  activeSegment,
  className,
  onCollapse,
  onMobileClose,
}: {
  activeSegment: string | null;
  className: string;
  onCollapse: () => void;
  onMobileClose: () => void;
}) {
  return (
    <aside
      id="dashboard-sidebar"
      className={`absolute inset-x-0 top-15 z-20 max-h-[calc(100svh-3.75rem)] flex-col overflow-y-auto border-b border-zinc-800 bg-[#101012] px-2 md:sticky md:inset-x-auto md:top-0 md:h-svh md:max-h-none md:w-[258px] md:shrink-0 md:border-r md:border-b-0 ${className}`}
    >
      <div className="flex h-16.5 shrink-0 items-center justify-between px-1.5">
        <Link href="/dashboard" onNavigate={onMobileClose} className="inline-flex items-center gap-2.75 text-xl font-semibold tracking-tight">
          <span className="grid size-9 place-items-center rounded-[10px] border border-indigo-400/80 bg-indigo-500 text-white shadow-xs">
            <DashboardIcon name="brand" className="size-5.5" />
          </span>
          PatchPilot
        </Link>
        <button
          type="button"
          onClick={onCollapse}
          aria-label="Collapse sidebar"
          className="hidden size-8 cursor-pointer place-items-center rounded-md text-zinc-400 hover:bg-zinc-800 hover:text-white focus-visible:outline-indigo-400 md:grid"
        >
          <DashboardIcon name="panel" />
        </button>
      </div>

      <div className="mt-2 flex min-h-14.5 shrink-0 items-center gap-2.5 rounded-[9px] border border-zinc-800 bg-[#17171a] px-2.5">
        <span aria-hidden="true" className="grid size-8 place-items-center rounded-lg border border-indigo-400/20 bg-indigo-400/15 text-sm font-semibold text-indigo-200">P</span>
        <div className="min-w-0">
          <p className="truncate text-[13px] font-semibold">PatchPilot Workspace</p>
          <p className="text-[11px] text-zinc-400">Personal workspace</p>
        </div>
      </div>

      <nav aria-label="Workspace navigation" className="flex flex-col gap-6 py-5">
        {dashboardNavigation.map(({ title, items }) => (
          <div key={title}>
            <p className="mb-2 px-2.5 text-[10px] font-medium tracking-[0.12em] text-zinc-400 uppercase">{title}</p>
            <ul className="space-y-0.5">
              {items.map(({ label, icon, segment }) => (
                <li key={label}>
                  <Link
                    href={segment === null ? "/dashboard" : `/dashboard/${segment}`}
                    aria-current={segment === activeSegment ? "page" : undefined}
                    onNavigate={onMobileClose}
                    className="flex min-h-10 items-center gap-3 rounded-md border border-transparent px-3 text-[13px] text-zinc-400 hover:bg-zinc-800 hover:text-zinc-100 focus-visible:outline-indigo-400 aria-[current=page]:border-indigo-400/25 aria-[current=page]:bg-indigo-500/10 aria-[current=page]:font-semibold aria-[current=page]:text-indigo-200"
                  >
                    <DashboardIcon name={icon} />
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>

      <div className="mt-auto border-t border-zinc-800 px-2.5 py-4 text-xs text-zinc-400">
        <span className="inline-flex items-center gap-2">
          <span className="size-1.5 rounded-full bg-indigo-400" aria-hidden="true" />
          Demo workspace
        </span>
      </div>
    </aside>
  );
}

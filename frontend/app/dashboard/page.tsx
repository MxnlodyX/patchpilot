import type { Metadata } from "next";
import ConnectRepository from "./_components/connect-repository";
import DashboardIcon from "./_components/dashboard-icon";
import DashboardPageHeader from "./_components/dashboard-page-header";

const title = "Overview";

export const metadata: Metadata = { title };

export default function DashboardOverview() {
  return (
    <>
      <DashboardPageHeader
        title={title}
        description="Monitor your security posture and keep dependencies up to date."
        actions={
          <div className="flex flex-wrap gap-2.5">
            <button
              type="button"
              disabled
              className="inline-flex min-h-9 items-center gap-2 rounded-lg border border-zinc-800 bg-[#161618] px-3.5 text-[13px] font-semibold text-zinc-100"
            >
              <DashboardIcon name="play" className="size-3.5 shrink-0" />
              Run scan
            </button>
            <ConnectRepository />
          </div>
        }
      />

      <div className="mt-5 flex flex-wrap items-center justify-between gap-x-4 gap-y-2 text-xs">
        <p className="flex items-center gap-2 text-zinc-400">
          <span aria-hidden="true" className="size-1.5 shrink-0 rounded-full bg-green-500 ring-3 ring-green-500/15" />
          <span>All systems operational <span className="text-zinc-500">· Demo</span></span>
        </p>
        <p className="text-zinc-500">Last updated just now</p>
      </div>
    </>
  );
}

import type { Metadata } from "next";
import { Suspense } from "react";
import ScanWorkspace from "./_components/connect-repository";
import DashboardPageHeader from "./_components/dashboard-page-header";

export const metadata: Metadata = { title: "Dependency scanner" };

export default function DashboardOverview() {
  return (
    <>
      <DashboardPageHeader title="Scanner" description="Scan a GitHub branch for known npm dependency vulnerabilities." />
      <Suspense fallback={<div className="pp-card pp-empty" role="status">Loading scanner…</div>}>
        <ScanWorkspace />
      </Suspense>
    </>
  );
}

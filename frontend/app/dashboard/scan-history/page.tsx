import type { Metadata } from "next";
import DashboardPageHeader from "../_components/dashboard-page-header";
import { ScanHistory } from "../_components/scan-history";

export const metadata: Metadata = { title: "Scan history" };

export default function Page() {
  return (
    <>
      <DashboardPageHeader title="Scan history" description="Review previous scans, branch snapshots and advisory findings." />
      <ScanHistory />
    </>
  );
}
